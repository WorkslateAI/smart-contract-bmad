"""Dynamically generated MCP prompts (Story 6.10).

For every operation a ``guide_<tool_name>`` prompt is generated whose argument
slots are the operation's required arguments. The rendered prompt instructs the
agent how to invoke the tool — generated purely from operation metadata; no
endpoint-specific hand-written prompts exist.
"""

from __future__ import annotations

import inspect
import logging
from typing import Any

from fastmcp import FastMCP
from fastmcp.prompts import Prompt

from mcp_server.generation.arguments import ArgumentSpec
from mcp_server.parsing.model import Operation

logger = logging.getLogger(__name__)


def _build_prompt(
    mcp: FastMCP, operation: Operation, spec: ArgumentSpec
) -> None:
    required_fields = [
        (f, info)
        for f, info in spec.model.model_fields.items()
        if info.is_required() and f in spec.wire_names
    ]

    async def prompt_fn(**kwargs: Any) -> str:
        filled = ", ".join(
            f"{spec.wire_names.get(k, k)}={v!r}" for k, v in kwargs.items()
        )
        lines = [
            f"Call the `{operation.name}` tool to perform "
            f"{operation.method} {operation.path}.",
        ]
        if operation.summary:
            lines.append(f"Purpose: {operation.summary}")
        if filled:
            lines.append(f"With arguments: {filled}")
        required_wire = [spec.wire_names[f] for f, _ in required_fields]
        if required_wire:
            lines.append(f"Required arguments: {', '.join(required_wire)}")
        if spec.confirmation_gated:
            lines.append(
                "This is a sensitive operation — obtain an explicit "
                "confirmation_token from the operator before calling."
            )
        return "\n".join(lines)

    parameters = [
        inspect.Parameter(
            field_name,
            kind=inspect.Parameter.KEYWORD_ONLY,
            annotation=str,
        )
        for field_name, _ in required_fields
    ]
    prompt_fn.__signature__ = inspect.Signature(parameters=parameters)  # type: ignore[attr-defined]
    prompt_fn.__annotations__ = {p.name: p.annotation for p in parameters}
    prompt_fn.__name__ = f"guide_{operation.name}"
    prompt_fn.__doc__ = f"Guided invocation of {operation.method} {operation.path}"

    mcp.add_prompt(
        Prompt.from_function(
            prompt_fn,
            name=f"guide_{operation.name}",
            description=f"How to call {operation.name} "
            f"({operation.method} {operation.path})",
        )
    )


def register_prompts(
    mcp: FastMCP,
    operations: list[Operation],
    argument_specs: dict[str, ArgumentSpec],
) -> None:
    for operation in operations:
        spec = argument_specs.get(operation.name)
        if spec is not None:
            _build_prompt(mcp, operation, spec)
