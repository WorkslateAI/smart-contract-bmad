# EPIC06: Dynamic MCP Server Generation from OpenAPI Specifications

**Status:** Done - All 14 stories evidence-verified complete: parsing/generation/execution pipeline, authentication and policy, error taxonomy, resources/prompts, transports, hardened Docker packaging with compose service and CI Trivy scan (6.12), and the live-upstream end-to-end suite over both transports (6.14). Full mcp-server suite green locally 2026-12-15. Final reconciliation 2026-12.

## Epic Goal
Act as a Senior Enterprise Solution Architect and BMAD Product Manager.

Create a BMAD Epic titled:

**Dynamic OpenAPI to MCP Server Generation Using FastMCP**

**Epic Goal:**

Build a reusable Python-based integration framework that automatically converts existing OpenAPI 3.x specifications into a fully functional MCP Server using FastMCP.

The framework must dynamically parse REST API definitions, map API operations and schemas into MCP tools, generate validated tool arguments, register tools with FastMCP, and execute underlying REST operations through an asynchronous HTTPX client.

**Business Outcome:**
Enable AI agents and MCP-compatible clients to discover and interact with existing enterprise REST APIs without manually implementing individual MCP tools.

**Technical Requirements:**
1. OpenAPI JSON/YAML ingestion and validation.
2. OpenAPI endpoint, operation and schema parsing.
3. `$ref` resolution and reusable schema mapping.
4. Dynamic REST operation-to-MCP tool generation.
5. Pydantic-based request and response validation.
6. FastMCP dynamic tool registration.
7. Asynchronous HTTPX REST execution.
8. JWT, OAuth2 and API key authentication.
9. Secure credential management and authorization.
10. Standardized exception handling and observability.
11. MCP Resources and Prompts where applicable.
12. STDIO and Streamable HTTP transport support.
13. Docker deployment.
14. Automated unit and integration testing.

**Architecture Constraints:**
- Use Python 3.12+ and the current stable FastMCP API.
- Follow SOLID principles and clean architecture.
- Keep the MCP server independent of the existing REST backend.
- Do not modify existing REST API implementations.
- Avoid hardcoded API definitions and manually implemented endpoint-specific tools.
- Generate MCP tools dynamically from OpenAPI metadata.
- Apply explicit authorization controls to sensitive operations.
- Never automatically execute irreversible financial operations without appropriate authorization and confirmation.

**BMAD Deliverables:**
1. Epic description and business value.
2. Functional and non-functional requirements.
3. Technical architecture.
4. Epic acceptance criteria.
5. Dependency analysis.
6. Implementation stories with priorities.
7. Definition of Done.

Break the epic into independently deliverable stories with clear user value, implementation details, test scenarios and measurable acceptance criteria.

Before generating stories, inspect the existing repository and identify reusable components, technology constraints and architectural conventions.

Do not implement code during epic creation. Produce the epic and story breakdown first.