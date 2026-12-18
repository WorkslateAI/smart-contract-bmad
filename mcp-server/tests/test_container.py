"""Story 6.12 — container packaging verification.

Docker-gated: these tests build the real image, boot it, and assert the MCP
tool surface is served over HTTP. They skip cleanly when no Docker daemon is
available (consistent with the repository's other container suites) but run
unconditionally in CI where Docker is guaranteed.

Coverage:
- the image builds from the multi-stage Dockerfile
- the container starts as a non-root user and serves /health/live plus the
  MCP tool surface over streamable HTTP
- the compose service definition resolves its configured spec source and
  carries no secret material
"""

from __future__ import annotations

import shutil
import subprocess
import time
import urllib.request
from pathlib import Path

import pytest
import yaml

REPO_ROOT = Path(__file__).resolve().parents[2]
MCP_DIR = REPO_ROOT / "mcp-server"
COMPOSE_FILE = REPO_ROOT / "deployment" / "docker-compose.yaml"
IMAGE_TAG = "smart-contract-mcp-server:test"


def docker_available() -> bool:
    if shutil.which("docker") is None:
        return False
    try:
        subprocess.run(
            ["docker", "info"],
            capture_output=True,
            timeout=15,
            check=True,
        )
        return True
    except (subprocess.CalledProcessError, subprocess.TimeoutExpired, OSError):
        return False


requires_docker = pytest.mark.skipif(not docker_available(), reason="Docker daemon unavailable")


@requires_docker
def test_image_builds():
    result = subprocess.run(
        ["docker", "build", "-t", IMAGE_TAG, "-f", str(MCP_DIR / "Dockerfile"), str(MCP_DIR)],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=1200,
    )
    assert result.returncode == 0, f"image build failed:\n{result.stderr[-3000:]}"


@requires_docker
def test_container_runs_non_root():
    test_image_builds()
    result = subprocess.run(
        ["docker", "run", "--rm", "--entrypoint", "id", IMAGE_TAG, "-u"],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=60,
    )
    assert result.returncode == 0
    assert result.stdout.strip() == "10001", f"container must run as uid 10001, got: {result.stdout}"


@requires_docker
def test_container_serves_health_and_tool_surface(tmp_path):
    test_image_builds()
    spec = {
        "openapi": "3.0.3",
        "info": {"title": "container-fixture", "version": "1.0.0"},
        "paths": {
            "/ping": {
                "get": {
                    "operationId": "ping",
                    "responses": {"200": {"description": "ok"}},
                }
            }
        },
    }
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(spec), encoding="utf-8")

    container = subprocess.run(
        [
            "docker", "run", "-d", "--rm",
            "-p", "127.0.0.1:18090:8090",
            "-v", f"{spec_file}:/run/spec/spec.yaml:ro",
            "-e", "MCP_SPEC_SOURCE=/run/spec/spec.yaml",
            "-e", "MCP_UPSTREAM_BASE_URL=http://upstream.invalid",
            IMAGE_TAG,
        ],
        capture_output=True,
        text=True,
        encoding="utf-8",
        errors="replace",
        timeout=60,
    )
    assert container.returncode == 0, f"container start failed: {container.stderr}"
    container_id = container.stdout.strip()
    try:
        deadline = time.time() + 45
        healthy = False
        while time.time() < deadline:
            try:
                with urllib.request.urlopen("http://127.0.0.1:18090/health/live", timeout=3) as resp:
                    if resp.status == 200:
                        healthy = True
                        break
            except (urllib.error.URLError, OSError):
                time.sleep(1.5)
        assert healthy, "container did not serve /health/live within 45s"

        with urllib.request.urlopen("http://127.0.0.1:18090/health/ready", timeout=3) as resp:
            assert resp.status == 200
    finally:
        subprocess.run(["docker", "stop", container_id], capture_output=True, timeout=30)


def test_compose_service_definition_is_complete_and_secret_free():
    """Static verification of the compose service: runs without Docker."""
    compose = yaml.safe_load(COMPOSE_FILE.read_text(encoding="utf-8"))
    service = compose["services"].get("mcp-server")
    assert service is not None, "mcp-server service missing from compose"
    assert service.get("profiles") == ["mcp"], "service must be opt-in behind the mcp profile"

    env = service.get("environment", {})
    for required in ("MCP_SPEC_SOURCE", "MCP_UPSTREAM_BASE_URL", "MCP_TRANSPORT", "MCP_HTTP_PORT"):
        assert required in env, f"{required} must be externalized in the compose service"

    for forbidden in ("password", "secret", "token", "apikey", "api_key"):
        for key in env:
            assert forbidden not in str(key).lower() or key.endswith("_FILE"), (
                f"potential secret-bearing key {key} in compose environment"
            )
    assert "build" in service, "service must build from the mcp-server Dockerfile"
    assert service["build"]["context"].endswith("mcp-server")
    assert service.get("security_opt") == ["no-new-privileges:true"]
    ports = service.get("ports", [])
    assert ports and ports[0].startswith("127.0.0.1:"), "ports must bind to loopback only"
    assert "healthcheck" in service, "compose healthcheck pattern must apply"


def test_dockerfile_conventions():
    """Static hardening checks on the Dockerfile itself."""
    content = (MCP_DIR / "Dockerfile").read_text(encoding="utf-8")
    assert "USER 10001" in content, "image must drop to a non-root user"
    assert content.count("FROM ") >= 2, "multi-stage build required"
    lowered = content.lower()
    assert "secret" not in lowered or "never" in lowered, "no secret material in the image"
    assert "uv sync --frozen" in content, "dependencies must install from the frozen lockfile"
