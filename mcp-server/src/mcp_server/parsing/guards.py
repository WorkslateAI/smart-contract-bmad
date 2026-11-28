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


def _group_is_dangerous(pattern: str, start: int, end: int) -> bool:
    """True when a group quantified at ``end`` contains a quantifier itself.

    ``start``/``end`` index the ``(`` and ``)`` of the group. The group is
    dangerous when the character after ``)`` is a quantifier and the group's
    body (outside char classes and escapes) also contains a quantifier.
    """
    if end + 1 >= len(pattern) or pattern[end + 1] not in ("*", "+", "{", "?"):
        return False
    in_class = False
    i = start + 1
    while i < end:
        c = pattern[i]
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
