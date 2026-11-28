"""Runtime credential resolution (Story 6.8).

Credential material resolves exclusively from environment variables or mounted
secret files (``*_FILE`` variants). Values are returned as ``SecretStr`` so
they cannot be accidentally interpolated into logs or error messages; nothing
in this module ever writes a resolved value anywhere.
"""

from __future__ import annotations

import logging
import os
import re
from pathlib import Path

from pydantic import SecretStr

from mcp_server.observability.errors import UpstreamAuthError

logger = logging.getLogger(__name__)

_SCHEME_ENV = re.compile(r"[^A-Z0-9]+")


def env_key_for_scheme(scheme_name: str, suffix: str) -> str:
    """``apiKey`` scheme 'corp-key' + 'API_KEY' → ``MCP_CRED_CORP_KEY_API_KEY``."""
    cleaned = _SCHEME_ENV.sub("_", scheme_name.upper()).strip("_")
    return f"MCP_CRED_{cleaned}_{suffix}"


def resolve_secret(env_name: str) -> SecretStr | None:
    """Resolve a secret from ``env_name`` or ``env_name_FILE``.

    ``*_FILE`` points at a mounted secret file whose (trimmed) contents become
    the value. Returns ``None`` when neither variable is set.
    """
    direct = os.environ.get(env_name)
    if direct:
        return SecretStr(direct)
    file_path = os.environ.get(f"{env_name}_FILE")
    if file_path:
        try:
            path = Path(file_path)
            if os.name == "posix" and path.stat().st_mode & 0o077:
                # Warn, never fail — the operator may intentionally rely on
                # group-readable mounts; only the env var name is logged.
                logger.warning(
                    "credential file is group/world-readable",
                    extra={"event": "insecure_credential_file", "env": env_name},
                )
            content = path.read_text(encoding="utf-8").strip()
        except OSError as exc:
            raise UpstreamAuthError(
                f"Credential file for {env_name} is unreadable."
            ) from exc
        if content:
            return SecretStr(content)
    return None


def require_secret(env_name: str, *, context: str) -> SecretStr:
    """Resolve a required credential or fail fast with a generic error."""
    secret = resolve_secret(env_name)
    if secret is None:
        # Generic message: names the env var to configure, never a value.
        raise UpstreamAuthError(
            f"Missing credential for {context}. Configure {env_name} or "
            f"{env_name}_FILE."
        )
    return secret
