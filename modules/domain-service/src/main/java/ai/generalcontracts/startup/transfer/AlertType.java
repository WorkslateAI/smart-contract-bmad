package ai.generalcontracts.startup.transfer;

/** Operational signal types required by the transfer monitoring acceptance criteria. */
public enum AlertType {
    WORKFLOW_FAILURE,
    SCREENING_TIMEOUT,
    STUCK_TRANSFER,
    UNKNOWN_TRANSACTION,
    RECONCILIATION_MISMATCH
}
