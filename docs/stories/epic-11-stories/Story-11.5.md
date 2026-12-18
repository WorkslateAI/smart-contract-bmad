# Story 11.5 — Iterative Reconciliation Loop with Controlled Exit

**Story Points:** 8
**Status:** Ready

As a workflow implementer,
I want the output of the ad-hoc subprocess routed back into the Bedrock AI agent with a controlled iteration mechanism,
so that reconciliation quality improves iteratively without risking infinite execution.

## Acceptance Criteria

- The output of the Step 3 ad-hoc subprocess is routed back into the AWS Bedrock AI agent from Step 2 (the same agent definition, not a duplicate task).
- The AI agent consumes subprocess results and: re-evaluates transaction correlations, reviews unmatched and disputed transactions, identifies additional matching opportunities, determines whether further MCP activities are required, and updates reconciliation confidence and evidence.
- A controlled iteration mechanism is implemented in BPMN: if additional reconciliation is required, flow returns to Step 3 executing only the required MCP activities, then returns to Step 4 for AI evaluation; if reconciliation is complete, the loop exits and flow continues to Step 5.
- Explicit loop-exit conditions are defined (e.g. no further matching opportunities, confidence threshold reached).
- Iteration count is tracked in a process variable and incremented each cycle.
- A maximum iteration limit is enforced; exceeding it forces loop exit with a flagged status rather than infinite execution.
- The iteration decision (continue/exit, rationale, activities requested) is captured in process variables for audit.
- Tests cover: single-pass exit, multi-iteration convergence, and max-iteration forced exit.

## Dependencies

- Story 11.4 — ad-hoc subprocess results feed the iteration.

## References

- Epic — [Camunda BPMN Reconciliation Workflow](../../epics/epic-11-workflow.md), Step 4
