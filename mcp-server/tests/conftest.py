"""Shared fixtures: a representative spec document and a built parsed API."""

from __future__ import annotations

from pathlib import Path
from typing import Any

import pytest
import yaml

from mcp_server.config.settings import AuthzPolicy, Settings
from mcp_server.parsing.parser import SpecParser

FIXTURES = Path(__file__).parent / "fixtures"
SAMPLE_SPEC = FIXTURES / "sample-api.yaml"


@pytest.fixture()
def sample_spec() -> dict[str, Any]:
    return yaml.safe_load(SAMPLE_SPEC.read_text(encoding="utf-8"))


@pytest.fixture()
def parsed_api(sample_spec: dict[str, Any]):
    return SpecParser().parse(sample_spec)


@pytest.fixture()
def settings(tmp_path: Path, sample_spec: dict[str, Any]) -> Settings:
    spec_file = tmp_path / "spec.yaml"
    spec_file.write_text(yaml.safe_dump(sample_spec), encoding="utf-8")
    return Settings.model_validate(
        {
            "spec_source": str(spec_file),
            "upstream_base_url": "https://api.test",
            "authz_policy": AuthzPolicy({"default_write": "deny", "rules": []}),
        }
    )
