# syntax=docker/dockerfile:1
# Multi-stage build for the generated MCP server (Story 6.12).
# Produces a minimal, non-root image running the streamable-HTTP transport.

FROM python:3.12-alpine AS build
WORKDIR /workspace
# uv is build tooling only; the runtime image carries no package installer.
# The locked dependency set in uv.lock is what actually pins the environment.
RUN pip install --no-cache-dir uv
COPY pyproject.toml uv.lock README.md ./
COPY src ./src
# Install into an isolated venv with the frozen lockfile - no dev dependencies.
RUN uv sync --frozen --no-dev --no-editable

FROM python:3.12-alpine
WORKDIR /app
# Non-root runtime user with a real home, matching the deployment Dockerfile convention.
RUN addgroup -g 10001 appgroup && adduser -D -H -h /home/appuser -u 10001 -G appgroup appuser \
    && mkdir -p /home/appuser && chown 10001:10001 /home/appuser
COPY --from=build --chown=10001:10001 /workspace/.venv /app/.venv
# Secret material is never copied in: credentials arrive via env vars or mounted files.
ENV PATH="/app/.venv/bin:$PATH" \
    PYTHONUNBUFFERED=1 \
    PYTHONDONTWRITEBYTECODE=1 \
    MCP_TRANSPORT=http \
    MCP_HTTP_HOST=0.0.0.0 \
    MCP_HTTP_PORT=8090
USER 10001:10001
EXPOSE 8090
ENTRYPOINT ["python", "-m", "mcp_server"]
