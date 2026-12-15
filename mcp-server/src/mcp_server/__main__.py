"""Entrypoint: ``mcp-server`` / ``python -m mcp_server``.

Loads externalized settings, configures structured logging, builds the server
(fail-fast on spec errors — no partial surface), and runs the configured
transport.
"""

from __future__ import annotations

import asyncio
import logging
import sys

from dotenv import load_dotenv

from mcp_server.config.settings import Settings
from mcp_server.observability.errors import McpServerError
from mcp_server.observability.logging import configure_logging
from mcp_server.server import build_server
from mcp_server.transport.runner import run

logger = logging.getLogger(__name__)


async def _amain() -> int:
    # .env supplies values exactly like exported env vars (real env wins) so
    # MCP_CRED_* credentials resolved via os.environ see file-supplied values.
    load_dotenv(".env")
    # Populated from MCP_* env vars / .env by pydantic-settings — no constructor args.
    settings = Settings()  # type: ignore[call-arg]
    configure_logging(json_output=settings.log_json, level=settings.log_level)
    for warning in settings.security_warnings():
        logger.warning(warning, extra={"event": "insecure_config"})
    settings.enforce_security_policy()
    built = await build_server(settings)
    try:
        await run(built.mcp, settings)
    finally:
        await built.executor.aclose()
    return 0


def main() -> None:
    try:
        sys.exit(asyncio.run(_amain()))
    except McpServerError as exc:
        # Single actionable startup error — never a partial server.
        print(exc.client_message(), file=sys.stderr)
        sys.exit(2)


if __name__ == "__main__":
    main()
