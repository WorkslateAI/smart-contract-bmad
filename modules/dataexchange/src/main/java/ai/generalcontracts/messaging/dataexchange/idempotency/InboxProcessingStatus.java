package ai.generalcontracts.messaging.dataexchange.idempotency;

/**
 * Inbox processing lifecycle. A claimed entry starts {@link #PROCESSING}; it is either
 * completed in the same transaction as the business work or marked {@link #FAILED} by the
 * dead-letter handler once retries are exhausted.
 */
public enum InboxProcessingStatus {
    PROCESSING,
    COMPLETED,
    FAILED
}
