package ai.generalcontracts.startup.transfer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

@ExtendWith(MockitoExtension.class)
class StuckTransferDetectorTest {
    @Mock
    private TransferInstructionRepository instructionRepository;
    @Mock
    private TransferAlertService alertService;

    private StuckTransferDetector detector;

    @BeforeEach
    void setUp() {
        detector = new StuckTransferDetector(instructionRepository, alertService, 30);
    }

    private TransferInstruction instruction(String id, TransferStatus status) {
        TransferInstruction instruction = new TransferInstruction();
        instruction.setInstructionId(id);
        instruction.setCorrelationId(id);
        instruction.setStatus(status);
        return instruction;
    }

    @Test
    void sweepRaisesStuckTransferAlertForStaleInstructions() {
        TransferInstruction stale = instruction("ins-stale", TransferStatus.SCREENING_PENDING);
        when(instructionRepository.findByStatusInAndUpdatedAtBefore(any(), any(Instant.class)))
            .thenReturn(List.of(stale));

        detector.sweep();

        verify(alertService).raise(eq(AlertType.STUCK_TRANSFER), eq(stale));
    }

    @Test
    void sweepDoesNothingWhenNothingIsStuck() {
        when(instructionRepository.findByStatusInAndUpdatedAtBefore(any(), any(Instant.class)))
            .thenReturn(List.of());

        detector.sweep();

        verify(alertService, never()).raise(any(), any());
    }

    @Test
    void repositoryFailureNeverPropagates() {
        when(instructionRepository.findByStatusInAndUpdatedAtBefore(any(), any(Instant.class)))
            .thenThrow(new RuntimeException("mongo unreachable"));

        assertDoesNotThrow(() -> detector.sweep());
        verify(alertService, never()).raise(any(), any());
    }

    @Test
    void terminalStatusesAreExcludedFromTheStuckSet() {
        for (TransferStatus terminal : new TransferStatus[] {
            TransferStatus.COMPLETED, TransferStatus.CANCELLED, TransferStatus.VALIDATION_FAILED,
            TransferStatus.COMPLIANCE_REJECTED, TransferStatus.TRANSACTION_REVERTED
        }) {
            assertTrue(!StuckTransferDetector.NON_TERMINAL_STATUSES.contains(terminal),
                terminal + " is terminal and must never be treated as stuck");
        }
    }
}
