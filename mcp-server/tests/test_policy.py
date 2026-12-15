"""Story 6.8 — authorization policy and confirmation gating."""

from __future__ import annotations

import pytest
from pydantic import SecretStr

from mcp_server.config.settings import AuthzPolicy
from mcp_server.observability.errors import AuthorizationDenied
from mcp_server.parsing.model import Operation
from mcp_server.security.policy import Authorizer, Decision


def _authorizer(policy_dict=None, token="tok-123"):  # noqa: S107 — test-only fixture default, never a real credential
    return Authorizer(
        AuthzPolicy(policy_dict or {"default_write": "deny", "rules": []}),
        SecretStr(token) if token else None,
    )


def test_safe_method_allowed_by_default():
    authorizer = _authorizer()
    op = Operation(name="r", method="GET", path="/x")
    assert authorizer.evaluate(op).decision is Decision.ALLOW


def test_write_denied_by_default():
    authorizer = _authorizer()
    op = Operation(name="w", method="POST", path="/x")
    assert authorizer.evaluate(op).decision is Decision.DENY
    with pytest.raises(AuthorizationDenied):
        authorizer.enforce(op, None)


def test_rule_allowlist_permits_write():
    authorizer = _authorizer(
        {"default_write": "deny", "rules": [{"methods": ["POST"], "paths": ["/safe"], "action": "allow"}]}
    )
    op = Operation(name="w", method="POST", path="/safe")
    authorizer.enforce(op, None)  # should not raise


def test_irreversible_requires_confirmation():
    authorizer = _authorizer()
    op = Operation(name="del", method="DELETE", path="/x", irreversible=True)
    assert authorizer.evaluate(op).decision is Decision.REQUIRE_CONFIRMATION
    with pytest.raises(AuthorizationDenied):
        authorizer.enforce(op, None)
    with pytest.raises(AuthorizationDenied):
        authorizer.enforce(op, "wrong-token")
    authorizer.enforce(op, "tok-123")  # valid token → allowed


def test_confirm_rule_requires_token():
    authorizer = _authorizer(
        {"default_write": "deny", "rules": [{"methods": ["POST"], "paths": ["/pay*"], "action": "confirm"}]}
    )
    op = Operation(name="pay", method="POST", path="/pay")
    with pytest.raises(AuthorizationDenied):
        authorizer.enforce(op, None)
    authorizer.enforce(op, "tok-123")


def test_tag_rule_matches():
    authorizer = _authorizer(
        {"default_write": "allow", "rules": [{"tags": ["admin"], "action": "deny"}]}
    )
    op = Operation(name="a", method="GET", path="/x", tags=("admin",))
    with pytest.raises(AuthorizationDenied):
        authorizer.enforce(op, None)


def test_confirm_without_configured_token_denied():
    authorizer = _authorizer(token=None)
    op = Operation(name="del", method="DELETE", path="/x", irreversible=True)
    with pytest.raises(AuthorizationDenied):
        authorizer.enforce(op, "anything")
