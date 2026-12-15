package ai.generalcontracts.startup.transfer;

import java.time.Clock;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Periodic sweep that raises STUCK_TRANSFER alerts for instructions sitting in a
 * non-terminal status beyond the configured threshold. Non-terminal means the
 * transfer still owes a resolution: terminal outcomes (completed, cancelled,
 * rejected, failed validation, reverted) never alert.
 *
 * <p>Deduplication in {@link TransferAlertService} makes the sweep idempotent:
 * an instruction alerts once per signal type no matter how many sweeps observe it.
 */
public class StuckTransferDetector {
    private static final Log LOG = LogFactory.getLog(StuckTransferDetector.class);

    static final Set<TransferStatus> NON_TERMINAL_STATUSES = EnumSet.of(
        TransferStatus.RECEIVED,
        TransferStatus.WORKFLOW_START_UNKNOWN,
        TransferStatus.VALIDATING,
        TransferStatus.SCREENING_PENDING,
        TransferStatus.COMPLIANCE_APPROVED,
        TransferStatus.MANUAL_REVIEW,
        TransferStatus.COMPLIANCE_HOLD,
        TransferStatus.READY_FOR_EXECUTION,
        TransferStatus.SUBMISSION_IN_PROGRESS,
        TransferStatus.TRANSACTION_SUBMITTED,
        TransferStatus.TRANSACTION_PENDING,
        TransferStatus.TRANSACTION_UNKNOWN,
        TransferStatus.TRANSACTION_CONFIRMED,
        TransferStatus.RECONCILIATION_PENDING,
        TransferStatus.RECONCILIATION_MISMATCH
    );

    private final TransferInstructionRepository instructionRepository;
    private final TransferAlertService alertService;
    private final Clock clock;
    private final long stuckThresholdMinutes;

    public StuckTransferDetector(
        TransferInstructionRepository instructionRepository,
        TransferAlertService alertService,
        long stuckThresholdMinutes
    ) {
        this(instructionRepository, alertService, stuckThresholdMinutes, Clock.systemUTC());
    }

    StuckTransferDetector(
        TransferInstructionRepository instructionRepository,
        TransferAlertService alertService,
        long stuckThresholdMinutes,
        Clock clock
    ) {
        this.instructionRepository = instructionRepository;
        this.alertService = alertService;
        this.stuckThresholdMinutes = stuckThresholdMinutes;
        this.clock = clock;
    }

    @Scheduled(
        fixedDelayString = "${app.transfer.alerts.sweep-interval-ms:300000}",
        initialDelayString = "${app.transfer.alerts.sweep-initial-delay-ms:60000}"
    )
    public void sweep() {
        Instant cutoff = clock.instant().minus(stuckThresholdMinutes, ChronoUnit.MINUTES);
        List<TransferInstruction> stuck;
        try {
            stuck = instructionRepository.findByStatusInAndUpdatedAtBefore(NON_TERMINAL_STATUSES, cutoff);
        } catch (RuntimeException repositoryFailure) {
            LOG.warn("transfer-alert stuck sweep unavailable error=" + repositoryFailure.getClass().getSimpleName());
            return;
        }
        for (TransferInstruction instruction : stuck) {
            alertService.raise(AlertType.STUCK_TRANSFER, instruction);
        }
    }
}
