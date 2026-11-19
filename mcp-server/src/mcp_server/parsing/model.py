"""Normalized operation model — the single authoritative internal
representation produced by the parser (Story 6.3) and consumed by model
generation (6.4), tool registration (6.5), execution (6.6), auth (6.7), and
authorization (6.8). No layer re-walks the raw spec tree.
"""

from __future__ import annotations

from typing import Any, Literal

from pydantic import BaseModel, ConfigDict, Field

ParameterLocation = Literal["path", "query", "header", "cookie"]

Schema = dict[str, Any]


class Parameter(BaseModel):
    """A normalized path/query/header/cookie parameter."""

    model_config = ConfigDict(frozen=True, populate_by_name=True)

    name: str
    location: ParameterLocation
    required: bool = False
    description: str = ""
    schema_: Schema = Field(default_factory=dict, alias="schema")


class RequestBody(BaseModel):
    """Normalized request body: media type → resolved schema."""

    model_config = ConfigDict(frozen=True)

    required: bool = False
    description: str = ""
    media_types: dict[str, Schema] = Field(default_factory=dict)


class ResponseInfo(BaseModel):
    """Normalized response for one status code."""

    model_config = ConfigDict(frozen=True)

    description: str = ""
    media_types: dict[str, Schema] = Field(default_factory=dict)


class SecurityRequirement(BaseModel):
    """One security requirement alternative (scheme name → scopes)."""

    model_config = ConfigDict(frozen=True)

    schemes: dict[str, list[str]] = Field(default_factory=dict)


class Operation(BaseModel):
    """A fully normalized REST operation — everything generation needs."""

    model_config = ConfigDict(frozen=True)

    name: str  # deterministic tool name (operationId or generated)
    method: str  # upper-case HTTP method
    path: str  # path template, e.g. /orders/{id}
    summary: str = ""
    description: str = ""
    tags: tuple[str, ...] = ()
    parameters: tuple[Parameter, ...] = ()
    request_body: RequestBody | None = None
    responses: dict[str, ResponseInfo] = Field(default_factory=dict)
    security: tuple[SecurityRequirement, ...] = ()
    idempotent: bool = False
    irreversible: bool = False
    financial: bool = False

    @property
    def requires_confirmation(self) -> bool:
        """Spec-declared sensitive operation (x-irreversible / x-financial)."""
        return self.irreversible or self.financial


class SecuritySchemeInfo(BaseModel):
    """A normalized ``components/securitySchemes`` entry."""

    model_config = ConfigDict(frozen=True)

    name: str
    type: str  # apiKey | http | oauth2 | openIdConnect
    api_key_name: str = ""
    api_key_in: ParameterLocation | None = None
    http_scheme: str = ""
    token_url: str = ""


class ParsedApi(BaseModel):
    """The whole normalized API — output of the parser, input to everything."""

    model_config = ConfigDict(frozen=True)

    title: str = "API"
    version: str = ""
    operations: tuple[Operation, ...] = ()
    security_schemes: dict[str, SecuritySchemeInfo] = Field(default_factory=dict)
    raw_spec: Schema = Field(default_factory=dict)
