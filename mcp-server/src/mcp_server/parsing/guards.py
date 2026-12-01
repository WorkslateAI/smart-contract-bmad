"""Spec-content vetting for parser and model generation.

Every schema the spec supplies is untrusted input: ``pattern`` strings become
live regexes inside generated Pydantic models, and constraint magnitudes drive
allocations. :class:`SchemaGuards` vets both before they can be used:

- ``pattern`` is rejected when a quantified group itself contains a
  quantifier (``(a+)+``, ``(x*){2,}`` — the classic nested-quantifier ReDoS
  shape) or when a bounded repetition is absurdly large. The check is a
  conservative heuristic: it cannot prove a regex safe, only reject the
  constructs known to produce exponential backtracking.
- Magnitudes (``maxLength``/``minLength``, ``maxItems``/``minItems``,
  ``maxProperties``/``minProperties``, ``enum`` cardinality, numeric bounds)
  are rejected above configurable ceilings rather than silently coerced.
- Schema-tree walks are iterative with a depth bound so vetting itself can
  never recurse-crash on hostile nesting.

All rejections raise :class:`SpecLoadError` — a spec carrying a hostile
construct fails the whole boot rather than partially degrading.
"""

from __future__ import annotations

import re
from typing import Any

from mcp_server.observability.errors import SpecLoadError

_MAX_REGEX_REPEAT = 1000
_MAX_NUMERIC_BOUND = 1e15
_QUANTIFIERS = ("*", "+", "{", "?")
_SCHEMA_KEYS = ("properties", "patternProperties", "items", "additionalProperties",
                "allOf", "anyOf", "oneOf", "not", "if", "then", "else",
                "prefixItems", "contains")


def _strip_group_prefix(body: str) -> str:
    """Remove non-content group syntax such as ``?:`` or a group name."""
    for prefix in ("?:", "?=", "?!", "?>", "?<=", "?<!"):
        if body.startswith(prefix):
            return body[len(prefix):]
    if body.startswith("?P<") or body.startswith("?<"):
        end = body.find(">")
        if end != -1:
            return body[end + 1:]
    return body


def _outer_quantifier(pattern: str, end: int) -> tuple[bool, int | None]:
    """Return whether ``end`` is quantified and its maximum repetition.

    ``None`` as the maximum means unbounded. Malformed or absent repetition
    syntax is treated as no quantifier; invalid regexes fail later at compile
    time, while this heuristic remains deliberately conservative.
    """
    if end + 1 >= len(pattern):
        return False, 0
    marker = pattern[end + 1]
    if marker == "?":
        return True, 1
    if marker in ("*", "+"):
        return True, None
    if marker != "{":
        return False, 0
    close = pattern.find("}", end + 2)
    if close == -1:
        return False, 0
    parts = pattern[end + 2:close].split(",", 1)
    try:
        if len(parts) == 1:
            upper = int(parts[0])
        elif parts[1] == "":
            upper = None
        else:
            upper = int(parts[1])
    except ValueError:
        return False, 0
    return True, upper


def _contains_quantifier(body: str) -> bool:
    """Whether a group body contains a quantifier outside classes/escapes."""
    in_class = False
    i = 0
    while i < len(body):
        c = body[i]
        if c == "\\":
            i += 2
            continue
        if c == "[":
            in_class = True
        elif c == "]":
            in_class = False
        elif not in_class and c in _QUANTIFIERS:
            return True
        i += 1
    return False


def _escape_matches(code: str, char: str) -> bool:
    if code == "d":
        return char.isdigit()
    if code == "D":
        return not char.isdigit()
    if code == "w":
        return char.isalnum() or char == "_"
    if code == "W":
        return not (char.isalnum() or char == "_")
    if code == "s":
        return char.isspace()
    if code == "S":
        return not char.isspace()
    literals = {"n": "\n", "r": "\r", "t": "\t", "f": "\f", "v": "\v"}
    return char == literals.get(code, code)


def _read_class_item(expr: str, index: int, end: int) -> tuple[str, str, int]:
    if expr[index] == "\\" and index + 1 < end:
        return "escape", expr[index + 1], index + 2
    return "literal", expr[index], index + 1


def _class_matches(expr: str, char: str) -> bool:
    """Evaluate simple character-class membership for separator analysis."""
    end = len(expr) - 1
    index = 1
    negated = index < end and expr[index] == "^"
    if negated:
        index += 1
    matched = False
    while index < end:
        kind, value, next_index = _read_class_item(expr, index, end)
        if (
            kind == "literal"
            and next_index + 1 < end
            and expr[next_index] == "-"
        ):
            end_kind, end_value, after_range = _read_class_item(expr, next_index + 1, end)
            if end_kind != "literal":
                return True  # unknown construct: conservative for a safety check
            matched = matched or ord(value) <= ord(char) <= ord(end_value)
            index = after_range
            continue
        item_matches = (
            _escape_matches(value, char) if kind == "escape" else char == value
        )
        matched = matched or item_matches
        index = next_index
    return not matched if negated else matched


def _read_literal(body: str, index: int) -> tuple[str, int] | None:
    if index >= len(body):
        return None
    char = body[index]
    if char == "\\":
        if index + 1 >= len(body) or body[index + 1] in "dDwWsS":
            return None
        code = body[index + 1]
        literals = {"n": "\n", "r": "\r", "t": "\t", "f": "\f", "v": "\v"}
        return literals.get(code, code), index + 2
    if char in ".[](){}*+?|^$":
        return None
    return char, index + 1


def _read_atom(body: str, index: int) -> tuple[str, int] | None:
    if index >= len(body):
        return None
    if body[index] == "[":
        cursor = index + 1
        if cursor < len(body) and body[cursor] == "^":
            cursor += 1
        if cursor < len(body) and body[cursor] == "]":
            cursor += 1
        while cursor < len(body):
            if body[cursor] == "\\":
                cursor += 2
                continue
            if body[cursor] == "]":
                return body[index:cursor + 1], cursor + 1
            cursor += 1
        return None
    if body[index] == "\\":
        if index + 1 < len(body):
            return body[index:index + 2], index + 2
        return None
    if body[index] in "(){}*+?|^$":
        return None
    return body[index], index + 1


def _atom_matches(atom: str, char: str) -> bool:
    if atom == ".":
        return char != "\n"
    if atom.startswith("[") and atom.endswith("]"):
        return _class_matches(atom, char)
    if atom.startswith("\\") and len(atom) == 2:
        return _escape_matches(atom[1], char)
    if len(atom) == 1:
        return atom == char
    return True  # unknown atom: conservative


def _has_unambiguous_separator(body: str) -> bool:
    """Recognize ``separator + atom+`` as the group's whole body.

    This is the common delimiter-separated-token idiom (for example
    ``( [A-Za-z]+)*``). Because the repeated atom cannot consume the mandatory
    leading separator, iteration boundaries are fixed rather than ambiguous.
    """
    first = _read_literal(body, 0)
    if first is None:
        return False
    separator, index = first
    atom_result = _read_atom(body, index)
    if atom_result is None:
        return False
    atom, index = atom_result
    if index >= len(body) or body[index] not in _QUANTIFIERS:
        return False
    if body[index] == "{":
        close = body.find("}", index + 1)
        if close == -1:
            return False
        index = close + 1
    else:
        index += 1
    if index < len(body) and body[index] in ("?", "+"):
        index += 1  # lazy/possessive suffix does not alter the repetition ceiling
    return index == len(body) and not _atom_matches(atom, separator)


def _group_is_dangerous(pattern: str, start: int, end: int) -> bool:
    """True when a repeated group can amplify nested backtracking.

    Optional groups do not repeat, so they cannot amplify an inner quantifier.
    A repeated group whose entire body is a mandatory separator followed by a
    quantified atom that excludes that separator has fixed iteration
    boundaries and is also not the catastrophic nested-quantifier shape.
    """
    quantified, maximum = _outer_quantifier(pattern, end)
    if not quantified or maximum == 1:
        return False
    body = _strip_group_prefix(pattern[start + 1:end])
    if not _contains_quantifier(body):
        return False
    return not _has_unambiguous_separator(body)


def _has_nested_quantifier(pattern: str) -> bool:
    """Scan for a quantified group whose body contains a quantifier."""
    stack: list[int] = []
    in_class = False
    escaped = False
    for i, c in enumerate(pattern):
        if escaped:
            escaped = False
            continue
        if c == "\\":
            escaped = True
            continue
        if c == "[" and not in_class:
            in_class = True
            continue
        if c == "]":
            in_class = False
            continue
        if in_class:
            continue
        if c == "(":
            stack.append(i)
        elif c == ")" and stack:
            start = stack.pop()
            if _group_is_dangerous(pattern, start, i):
                return True
    return False


def _has_absurd_bound(pattern: str) -> bool:
    """True when a ``{n}``/``{n,m}`` bound exceeds the repetition ceiling."""
    for match in re.finditer(r"\{(\d+)(?:,(\d*))?\}", pattern):
        lower = int(match.group(1))
        upper_raw = match.group(2)
        if lower > _MAX_REGEX_REPEAT:
            return True
        if upper_raw and int(upper_raw) > _MAX_REGEX_REPEAT:
            return True
    return False


class SchemaGuards:
    """Configurable vetting for untrusted spec schemas."""

    def __init__(
        self,
        *,
        max_enum_values: int = 256,
        max_string_length: int = 1_000_000,
        max_items: int = 10_000,
        max_properties: int = 1_000,
        max_depth: int = 64,
    ) -> None:
        self._max_enum_values = max_enum_values
        self._max_string_length = max_string_length
        self._max_items = max_items
        self._max_properties = max_properties
        self._max_depth = max_depth

    def vet_pattern(self, pattern: Any) -> None:
        """Reject a spec-supplied regex that looks ReDoS-capable."""
        if not isinstance(pattern, str):
            return
        if len(pattern) > self._max_string_length:
            raise SpecLoadError("A schema 'pattern' exceeds the length ceiling.")
        if _has_nested_quantifier(pattern):
            raise SpecLoadError(
                "A schema 'pattern' contains a nested quantifier (ReDoS risk)."
            )
        if _has_absurd_bound(pattern):
            raise SpecLoadError(
                "A schema 'pattern' contains an absurd repetition bound."
            )

    def _vet_node(self, node: dict[str, Any]) -> None:
        if "pattern" in node:
            self.vet_pattern(node["pattern"])
        enum = node.get("enum")
        if isinstance(enum, list) and len(enum) > self._max_enum_values:
            raise SpecLoadError("A schema 'enum' exceeds the value-count ceiling.")
        for key in ("maxLength", "minLength"):
            value = node.get(key)
            if isinstance(value, int) and value > self._max_string_length:
                raise SpecLoadError(f"A schema '{key}' exceeds the length ceiling.")
        for key in ("maxItems", "minItems"):
            value = node.get(key)
            if isinstance(value, int) and value > self._max_items:
                raise SpecLoadError(f"A schema '{key}' exceeds the item-count ceiling.")
        for key in ("maxProperties", "minProperties"):
            value = node.get(key)
            if isinstance(value, int) and value > self._max_properties:
                raise SpecLoadError(f"A schema '{key}' exceeds the property-count ceiling.")
        for key in ("minimum", "maximum", "exclusiveMinimum", "exclusiveMaximum"):
            value = node.get(key)
            if isinstance(value, (int, float)) and abs(value) > _MAX_NUMERIC_BOUND:
                raise SpecLoadError(f"A schema '{key}' exceeds the numeric bound ceiling.")

    def vet_schema(self, schema: Any) -> None:
        """Walk a schema subtree (iteratively, depth-bounded) and vet each node."""
        if not isinstance(schema, dict):
            return
        stack: list[tuple[Any, int]] = [(schema, 1)]
        while stack:
            node, depth = stack.pop()
            if depth > self._max_depth:
                raise SpecLoadError("A schema exceeds the nesting-depth ceiling.")
            if isinstance(node, dict):
                self._vet_node(node)
                for key in _SCHEMA_KEYS:
                    child = node.get(key)
                    if isinstance(child, dict):
                        if key in ("properties", "patternProperties"):
                            stack.extend((v, depth + 1) for v in child.values())
                        else:
                            stack.append((child, depth + 1))
                    elif isinstance(child, list):
                        stack.extend((item, depth + 1) for item in child)
            elif isinstance(node, list):
                stack.extend((item, depth + 1) for item in node)
