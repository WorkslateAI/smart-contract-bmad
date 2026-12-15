package ai.generalcontracts.startup.transfer;

import java.time.Clock;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.dao.DuplicateKeyException;

/**
 * Raises durable operational alerts for transfer signal conditions and delivers
 * them through every configured sink. Alerts are deduplicated per
 * (instructionId, alertType) through the unique index on the collection:
 * duplicate detection or duplicate delivery never produces a second alert.
 *
 * <p>Delivery is best-effort: sink failures are logged and never propagated,
 * so alerting can never break transfer processing.
 */
public class TransferAlertService {
    private static final Log LOG = LogFactory.getLog(TransferAlertService.class);

    private final OperationalAlertRepository alertRepository;
    private final List<AlertSink> sinks;
    private final Clock clock;

    public TransferAlertService(OperationalAlertRepository alertRepository, List<AlertSink> sinks) {
        this(alertRepository, sinks, Clock.systemUTC());
    }

    TransferAlertService(OperationalAlertRepository alertRepository, List<AlertSink> sinks, Clock clock) {
        this.alertRepository = alertRepository;
        this.sinks = sinks == null ? List.of() : List.copyOf(sinks);
        this.clock = clock;
    }

    /** Maps an instruction status to its alert type, if the status is a signal condition. */
    public static Optional<AlertType> alertTypeFor(TransferStatus status) {
        if (status == null) {
            return Optional.empty();
        }
        return switch (status) {
            case WORKFLOW_START_UNKNOWN -> Optional.of(AlertType.WORKFLOW_FAILURE);
            case COMPLIANCE_HOLD -> Optional.of(AlertType.SCREENING_TIMEOUT);
            case TRANSACTION_UNKNOWN -> Optional.of(AlertType.UNKNOWN_TRANSACTION);
            case RECONCILIATION_MISMATCH -> Optional.of(AlertType.RECONCILIATION_MISMATCH);
            default -> Optional.empty();
        };
    }

    /**
     * Raises the alert implied by the instruction's current status, if any.
     * Returns the persisted alert, or empty when the status is not a signal
     * condition or the alert already exists.
     */
    public Optional<OperationalAlert> raiseForStatus(TransferInstruction instruction) {
        return alertTypeFor(instruction.getStatus())
            .flatMap(type -> raise(type, instruction));
    }

    /**
     * Raises an alert of the given type for the instruction. Duplicate alerts for
     * the same instruction and type are silently absorbed: exactly one durable
     * alert exists per signal per instruction.
     */
    public Optional<OperationalAlert> raise(AlertType type, TransferInstruction instruction) {
        OperationalAlert alert = new OperationalAlert(
            UUID.randomUUID().toString(),
            type.name(),
            instruction.getInstructionId(),
            instruction.getCorrelationId(),
            instruction.getStatus() == null ? null : instruction.getStatus().name(),
            instruction.getReasonCode(),
            clock.instant()
        );
        try {
            OperationalAlert saved = alertRepository.save(alert);
            deliver(saved);
            return Optional.of(saved);
        } catch (DuplicateKeyException duplicate) {
            return Optional.empty();
        }
    }

    private void deliver(OperationalAlert alert) {
        for (AlertSink sink : sinks) {
            try {
                sink.deliver(alert);
            } catch (RuntimeException sinkFailure) {
                LOG.warn("transfer-alert sink failure sink=" + sink.getClass().getSimpleName()
                    + " type=" + alert.getAlertType()
                    + " instructionId=" + alert.getInstructionId());
            }
        }
    }
}
