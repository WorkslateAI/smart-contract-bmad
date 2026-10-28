package ai.generalcontracts.contracts.dto;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * Mirrors ai.generalcontracts.startup.transfer.TransferStatus (modules/persistence-mongo).
 */
@Schema(description = "Transfer instruction lifecycle state")
public enum TransferStatus {
    RECEIVED,
    WORKFLOW_START_UNKNOWN,
    VALIDATING,
    VALIDATION_FAILED,
    SCREENING_PENDING,
    COMPLIANCE_APPROVED,
    COMPLIANCE_REJECTED,
    MANUAL_REVIEW,
    COMPLIANCE_HOLD,
    READY_FOR_EXECUTION,
    SUBMISSION_IN_PROGRESS,
    TRANSACTION_SUBMITTED,
    TRANSACTION_PENDING,
    TRANSACTION_REVERTED,
    TRANSACTION_UNKNOWN,
    TRANSACTION_CONFIRMED,
    RECONCILIATION_PENDING,
    RECONCILIATION_MISMATCH,
    COMPLETED,
    CANCELLED
}
