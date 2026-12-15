package ai.generalcontracts.startup.transfer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;

@ExtendWith(MockitoExtension.class)
class TransferAlertServiceTest {
    @Mock
    private OperationalAlertRepository alertRepository;

    private List<OperationalAlert> delivered;
    private AlertSink recordingSink;
    private TransferAlertService service;

    @BeforeEach
    void setUp() {
        delivered = new ArrayList<>();
        recordingSink = delivered::add;
        service = new TransferAlertService(alertRepository, List.of(recordingSink));
    }

    private TransferInstruction instruction(TransferStatus status) {
        TransferInstruction instruction = new TransferInstruction();
        instruction.setInstructionId("ins-1");
        instruction.setCorrelationId("corr-1");
        instruction.setStatus(status);
        instruction.setReasonCode("SOME_REASON");
        instruction.setSourceWallet("0xdeadbeefdeadbeefdeadbeefdeadbeefdeadbeef");
        instruction.setDestinationWallet("0xbeefbeefbeefbeefbeefbeefbeefbeefbeefbeef");
        instruction.setAmount("1000.5");
        return instruction;
    }

    @Test
    void signalStatusesMapToRequiredAlertTypes() {
        assertEquals(Optional.of(AlertType.WORKFLOW_FAILURE),
            TransferAlertService.alertTypeFor(TransferStatus.WORKFLOW_START_UNKNOWN));
        assertEquals(Optional.of(AlertType.SCREENING_TIMEOUT),
            TransferAlertService.alertTypeFor(TransferStatus.COMPLIANCE_HOLD));
        assertEquals(Optional.of(AlertType.UNKNOWN_TRANSACTION),
            TransferAlertService.alertTypeFor(TransferStatus.TRANSACTION_UNKNOWN));
        assertEquals(Optional.of(AlertType.RECONCILIATION_MISMATCH),
            TransferAlertService.alertTypeFor(TransferStatus.RECONCILIATION_MISMATCH));
    }

    @Test
    void nonSignalStatusesProduceNoAlertType() {
        for (TransferStatus status : new TransferStatus[] {
            TransferStatus.RECEIVED, TransferStatus.VALIDATING, TransferStatus.SCREENING_PENDING,
            TransferStatus.COMPLIANCE_APPROVED, TransferStatus.COMPLETED, TransferStatus.CANCELLED
        }) {
            assertTrue(TransferAlertService.alertTypeFor(status).isEmpty(), status + " must not alert");
        }
    }

    @Test
    void raisePersistsAlertAndDeliversToSinks() {
        when(alertRepository.save(any(OperationalAlert.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));

        Optional<OperationalAlert> raised = service.raise(AlertType.STUCK_TRANSFER, instruction(TransferStatus.SCREENING_PENDING));

        assertTrue(raised.isPresent());
        assertEquals("ins-1", raised.get().getInstructionId());
        assertEquals("corr-1", raised.get().getCorrelationId());
        assertEquals(1, delivered.size());
        assertEquals("STUCK_TRANSFER", delivered.get(0).getAlertType());
    }

    @Test
    void duplicateAlertIsAbsorbedAndNotRedelivered() {
        when(alertRepository.save(any(OperationalAlert.class)))
            .thenThrow(new DuplicateKeyException("duplicate"));

        Optional<OperationalAlert> raised = service.raise(AlertType.STUCK_TRANSFER, instruction(TransferStatus.SCREENING_PENDING));

        assertTrue(raised.isEmpty());
        assertTrue(delivered.isEmpty());
    }

    @Test
    void sinkFailureNeverPropagates() {
        when(alertRepository.save(any(OperationalAlert.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));
        AlertSink broken = alert -> {
            throw new RuntimeException("channel down");
        };
        TransferAlertService tolerant = new TransferAlertService(alertRepository, List.of(broken, recordingSink));

        Optional<OperationalAlert> raised = tolerant.raise(AlertType.WORKFLOW_FAILURE, instruction(TransferStatus.WORKFLOW_START_UNKNOWN));

        assertTrue(raised.isPresent());
        assertEquals(1, delivered.size());
    }

    @Test
    void raiseForStatusSkipsNonSignalStatuses() {
        Optional<OperationalAlert> raised = service.raiseForStatus(instruction(TransferStatus.COMPLETED));

        assertTrue(raised.isEmpty());
        verify(alertRepository, never()).save(any());
    }

    @Test
    void raiseForStatusRaisesForSignalStatuses() {
        when(alertRepository.save(any(OperationalAlert.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));

        Optional<OperationalAlert> raised = service.raiseForStatus(instruction(TransferStatus.RECONCILIATION_MISMATCH));

        assertTrue(raised.isPresent());
        assertEquals("RECONCILIATION_MISMATCH", raised.get().getAlertType());
    }

    @Test
    void alertRecordCarriesNoSensitiveMaterial() {
        when(alertRepository.save(any(OperationalAlert.class)))
            .thenAnswer(invocation -> invocation.getArgument(0));

        OperationalAlert alert = service.raise(AlertType.UNKNOWN_TRANSACTION, instruction(TransferStatus.TRANSACTION_UNKNOWN))
            .orElseThrow();
        String json = WebhookAlertSink.toJson(alert);

        assertFalse(json.contains("deadbeef"), "wallet material must never appear in alerts");
        assertFalse(json.contains("1000.5"), "amounts must never appear in alerts");
        assertTrue(json.contains("corr-1"), "correlation id must be present for investigation");
        assertTrue(json.contains("ins-1"), "instruction id must be present for investigation");
    }
}
