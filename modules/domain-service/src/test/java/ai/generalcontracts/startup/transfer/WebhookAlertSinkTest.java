package ai.generalcontracts.startup.transfer;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class WebhookAlertSinkTest {

    private OperationalAlert alert() {
        return new OperationalAlert(
            "alert-1",
            "RECONCILIATION_MISMATCH",
            "ins-9",
            "corr-9",
            "RECONCILIATION_MISMATCH",
            "AMOUNT_MISMATCH",
            Instant.parse("2026-12-15T00:00:00Z")
        );
    }

    @Test
    void blankWebhookUrlIsRejected() {
        assertThrows(IllegalArgumentException.class, () -> new WebhookAlertSink(" "));
    }

    @Test
    void jsonPayloadContainsOnlyCorrelationFields() {
        String json = WebhookAlertSink.toJson(alert());

        assertTrue(json.contains("\"alertType\":\"RECONCILIATION_MISMATCH\""));
        assertTrue(json.contains("\"instructionId\":\"ins-9\""));
        assertTrue(json.contains("\"correlationId\":\"corr-9\""));
        assertTrue(json.contains("\"occurredAt\":\"2026-12-15T00:00:00Z\""));
        assertFalse(json.contains("wallet"));
        assertFalse(json.contains("amount\""), "no amount field may exist in alert payloads");
    }

    @Test
    void jsonEscapesQuotesBackslashesAndControlCharacters() {
        OperationalAlert hostile = new OperationalAlert(
            "a", "T", "ins\"\\1\n", "corr\t", "S", "R", Instant.parse("2026-12-15T00:00:00Z")
        );
        String json = WebhookAlertSink.toJson(hostile);

        assertTrue(json.contains("ins\\\"\\\\1\\n"), "quotes, backslashes, newlines must be escaped: " + json);
        assertFalse(json.contains("ins\"\\1\n"), "raw control characters must never reach the payload");
    }

    @Test
    void unreachableWebhookNeverThrows() {
        WebhookAlertSink sink = new WebhookAlertSink("http://127.0.0.1:1/unreachable");

        assertDoesNotThrow(() -> sink.deliver(alert()));
    }
}
