package ai.generalcontracts.startup.transfer;

/**
 * Delivery channel for operational alerts. Implementations must never propagate
 * failures to the caller: alert delivery is best-effort and must never affect
 * transfer processing.
 */
public interface AlertSink {
    void deliver(OperationalAlert alert);
}
