"""Declarative authorization policy for generated tools (Story 6.8).

Policy is externalized (``MCP_AUTHZ_POLICY`` JSON) and evaluated per tool call:

- Safe methods (GET/HEAD/OPTIONS) default to ``allow``.
- Non-safe methods default to the policy's ``default_write`` (``deny``).
- Rules match on method set, glob path patterns, and operation tags; the first
  matching rule wins.
- ``confirm`` actions — plus spec-declared ``x-irreversible``/``x-financial``
  operations — require the caller to pass a ``confirmation_token`` argument
  equal to ``MCP_CONFIRMATION_TOKEN``. No such operation executes without it.

Decisions are logged as allow/deny events with the propagated correlation id —
no principal identifiers, tokens, or request bodies.
"""

from __future__ import annotations

import fnmatch
import logging
from dataclasses import dataclass
from enum import Enum

from pydantic import SecretStr

from mcp_server.config.settings import AuthzPolicy, is_safe_method
from mcp_server.observability.errors import AuthorizationDenied
from mcp_server.parsing.model import Operation

logger = logging.getLogger(__name__)


class Decision(Enum):
    ALLOW = "allow"
    DENY = "deny"
    REQUIRE_CONFIRMATION = "confirm"


@dataclass(frozen=True)
class AuthzResult:
    decision: Decision
    rule_description: str


class Authorizer:
    """Evaluates the authorization policy against normalized operations."""

    def __init__(self, policy: AuthzPolicy, confirmation_token: SecretStr | None) -> None:
        self._policy = policy
        self._confirmation_token = confirmation_token

    def _rule_matches(self, methods: set[str], paths: list[str], tags: set[str], op: Operation) -> bool:
        if methods and op.method not in methods:
            return False
        if paths and not any(fnmatch.fnmatch(op.path, p) for p in paths):
            return False
        return not tags or not tags.isdisjoint(op.tags)

    def evaluate(self, op: Operation) -> AuthzResult:
        """Classify an operation before checking any caller token."""
        for index, rule in enumerate(self._policy.rules):
            if self._rule_matches(rule.methods, rule.paths, rule.tags, op):
                return AuthzResult(
                    Decision(rule.action), f"rule[{index}]"
                )
        if op.requires_confirmation:
            return AuthzResult(
                Decision.REQUIRE_CONFIRMATION, "x-irreversible/x-financial"
            )
        if is_safe_method(op.method):
            return AuthzResult(Decision.ALLOW, "safe-method default")
        return AuthzResult(Decision(self._policy.default_write), "default_write")

    def enforce(self, op: Operation, confirmation_token: str | None) -> None:
        """Raise :class:`AuthorizationDenied` unless the call is permitted.

        ``confirmation_token`` is compared in constant time against the
        configured secret. A ``confirm``-gated operation with no configured
        server-side token is denied outright.
        """
        result = self.evaluate(op)
        event = "authz"
        if result.decision is Decision.ALLOW:
            logger.info(
                "authorization allow",
                extra={"event": event, "action": "allow", "tool": op.name, "method": op.method, "path": op.path},
            )
            return
        if result.decision is Decision.DENY:
            logger.warning(
                "authorization deny",
                extra={"event": event, "action": "deny", "tool": op.name, "method": op.method, "path": op.path},
            )
            raise AuthorizationDenied(
                f"Operation {op.name} is denied by authorization policy ({result.rule_description})."
            )
        # REQUIRE_CONFIRMATION
        configured = self._confirmation_token
        import hmac

        token_ok = (
            configured is not None
            and confirmation_token is not None
            and hmac.compare_digest(
                configured.get_secret_value().encode(), confirmation_token.encode()
            )
        )
        if not token_ok:
            logger.warning(
                "authorization deny (missing/invalid confirmation)",
                extra={"event": event, "action": "deny", "tool": op.name, "method": op.method, "path": op.path},
            )
            raise AuthorizationDenied(
                f"Operation {op.name} requires a valid confirmation_token."
            )
        logger.info(
            "authorization allow (confirmed)",
            extra={"event": event, "action": "allow", "tool": op.name, "method": op.method, "path": op.path},
        )
