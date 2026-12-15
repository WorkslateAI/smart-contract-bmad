package ai.generalcontracts.startup.transfer;

import java.time.Instant;
import org.springframework.data.annotation.Id;
import org.springframework.data.mongodb.core.index.CompoundIndex;
import org.springframework.data.mongodb.core.mapping.Document;

/**
 * Append-only operational alert record. The unique (instructionId, alertType) index
 * guarantees one durable alert per instruction per signal type: duplicate delivery or
 * repeated detection never creates misleading duplicate alerts.
 *
 * <p>Deliberately free of wallet addresses, amounts, credentials, and signing material;
 * the record carries only correlation identifiers needed for investigation.
 */
@Document(collection = "operational_alerts")
@CompoundIndex(
    name = "operational_alert_dedupe_unique",
    def = "{'instructionId': 1, 'alertType': 1}",
    unique = true
)
public class OperationalAlert {
    @Id
    private String alertId;
    private String alertType;
    private String instructionId;
    private String correlationId;
    private String status;
    private String reasonCode;
    private Instant occurredAt;

    public OperationalAlert() {
    }

    public OperationalAlert(
        String alertId,
        String alertType,
        String instructionId,
        String correlationId,
        String status,
        String reasonCode,
        Instant occurredAt
    ) {
        this.alertId = alertId;
        this.alertType = alertType;
        this.instructionId = instructionId;
        this.correlationId = correlationId;
        this.status = status;
        this.reasonCode = reasonCode;
        this.occurredAt = occurredAt;
    }

    public String getAlertId() { return alertId; }
    public String getAlertType() { return alertType; }
    public String getInstructionId() { return instructionId; }
    public String getCorrelationId() { return correlationId; }
    public String getStatus() { return status; }
    public String getReasonCode() { return reasonCode; }
    public Instant getOccurredAt() { return occurredAt; }
}
