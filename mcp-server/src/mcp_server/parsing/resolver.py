"""Local ``$ref`` resolution with circular-reference detection (Story 6.3).

Resolves ``#/...`` references against the loaded document, including nested and
chained refs. Circular references terminate in a marker node
``{"x-circular-ref": "<pointer>"}`` — downstream model generation maps that
marker to a permissive free-form field. This is the defined non-crashing
behavior required by the story.
"""

from __future__ import annotations

import logging
from typing import Any

from mcp_server.observability.errors import SpecLoadError

logger = logging.getLogger(__name__)

CIRCULAR_MARKER = "x-circular-ref"


class RefResolver:
    """Resolves local ``$ref`` pointers inside a single OpenAPI document.

    ``max_depth`` bounds the live ``$ref`` chain length; ``max_nodes`` bounds
    the total number of dict/list nodes visited while resolving. Exceeding
    either budget raises :class:`SpecLoadError` — never ``RecursionError``.
    """

    def __init__(
        self,
        document: dict[str, Any],
        *,
        max_depth: int = 32,
        max_nodes: int = 50_000,
    ) -> None:
        self._document = document
        self._max_depth = max_depth
        self._nodes_remaining = max_nodes

    def _lookup(self, pointer: str) -> Any:
        """Resolve a ``#/a/b/c`` JSON pointer to the referenced node."""
        if not pointer.startswith("#/"):
            raise SpecLoadError(
                f"Only local $ref pointers are supported; got {pointer!r}."
            )
        node: Any = self._document
        for raw_segment in pointer[2:].split("/"):
            segment = raw_segment.replace("~1", "/").replace("~0", "~")
            if isinstance(node, dict) and segment in node:
                node = node[segment]
            else:
                raise SpecLoadError(
                    f"Unresolvable $ref {pointer!r} — missing segment {segment!r}."
                )
        return node

    def _budget(self) -> None:
        """Charge one visited node against the resolution budget."""
        self._nodes_remaining -= 1
        if self._nodes_remaining < 0:
            raise SpecLoadError("Spec resolution exceeded the resolved-node budget.")

    def resolve(self, node: Any, _stack: frozenset[str] = frozenset()) -> Any:
        """Deep-resolve ``node``, replacing ``$ref`` objects with their targets.

        Non-ref sibling keys on a ``$ref`` object are merged over the resolved
        target (OpenAPI 3.1 semantics; harmless on 3.0 specs).
        """
        if isinstance(node, list):
            self._budget()
            return [self.resolve(item, _stack) for item in node]
        if not isinstance(node, dict):
            return node
        self._budget()

        ref = node.get("$ref")
        if isinstance(ref, str):
            if ref in _stack:
                logger.warning("Circular $ref detected at %s — using marker node", ref)
                return {CIRCULAR_MARKER: ref}
            if len(_stack) >= self._max_depth:
                raise SpecLoadError(
                    f"$ref chain exceeds the depth budget at {ref!r}."
                )
            target = self._lookup(ref)
            resolved = self.resolve(target, _stack | {ref})
            siblings = {k: v for k, v in node.items() if k != "$ref"}
            if siblings and isinstance(resolved, dict):
                merged = dict(resolved)
                for key, value in siblings.items():
                    merged[key] = self.resolve(value, _stack)
                return merged
            if siblings:
                # Resolved target is a scalar; sibling keys cannot merge —
                # keep the resolved value and warn.
                logger.warning(
                    "Dropping sibling keys %s on scalar $ref %s",
                    sorted(siblings),
                    ref,
                )
            return resolved

        return {key: self.resolve(value, _stack) for key, value in node.items()}
