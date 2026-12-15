package ai.generalcontracts.startup.transfer;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;

/**
 * Delivers alerts to a configured webhook as JSON. The payload contains only
 * correlation identifiers, the signal type, and timestamps - never wallet
 * addresses, amounts, credentials, or signing material.
 *
 * <p>Delivery is best-effort with a bounded timeout: failures are logged and
 * never propagated, so a degraded alert channel cannot affect transfer processing.
 */
public class WebhookAlertSink implements AlertSink {
    private static final Log LOG = LogFactory.getLog(WebhookAlertSink.class);
    private static final Duration TIMEOUT = Duration.ofSeconds(5);

    private final URI endpoint;
    private final HttpClient client;

    public WebhookAlertSink(String webhookUrl) {
        this(webhookUrl, HttpClient.newBuilder().connectTimeout(TIMEOUT).build());
    }

    WebhookAlertSink(String webhookUrl, HttpClient client) {
        if (webhookUrl == null || webhookUrl.isBlank()) {
            throw new IllegalArgumentException("webhookUrl must not be blank");
        }
        this.endpoint = URI.create(webhookUrl);
        this.client = client;
    }

    @Override
    public void deliver(OperationalAlert alert) {
        try {
            HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(TIMEOUT)
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(toJson(alert)))
                .build();
            HttpResponse<Void> response = client.send(request, HttpResponse.BodyHandlers.discarding());
            if (response.statusCode() >= 400) {
                LOG.warn("transfer-alert webhook delivery rejected status=" + response.statusCode()
                    + " type=" + alert.getAlertType()
                    + " instructionId=" + alert.getInstructionId());
            }
        } catch (IOException | RuntimeException failure) {
            LOG.warn("transfer-alert webhook delivery failed type=" + alert.getAlertType()
                + " instructionId=" + alert.getInstructionId()
                + " error=" + failure.getClass().getSimpleName());
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            LOG.warn("transfer-alert webhook delivery interrupted type=" + alert.getAlertType()
                + " instructionId=" + alert.getInstructionId());
        }
    }

    static String toJson(OperationalAlert alert) {
        StringBuilder json = new StringBuilder(256);
        json.append('{');
        appendField(json, "alertType", alert.getAlertType());
        json.append(',');
        appendField(json, "instructionId", alert.getInstructionId());
        json.append(',');
        appendField(json, "correlationId", alert.getCorrelationId());
        json.append(',');
        appendField(json, "status", alert.getStatus());
        json.append(',');
        appendField(json, "reasonCode", alert.getReasonCode());
        json.append(',');
        appendField(json, "occurredAt", alert.getOccurredAt() == null ? null : alert.getOccurredAt().toString());
        json.append('}');
        return json.toString();
    }

    private static void appendField(StringBuilder json, String name, String value) {
        json.append('"').append(name).append('"').append(':');
        if (value == null) {
            json.append("null");
        } else {
            json.append('"').append(escape(value)).append('"');
        }
    }

    private static String escape(String value) {
        StringBuilder out = new StringBuilder(value.length() + 8);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                case '\n' -> out.append("\\n");
                case '\r' -> out.append("\\r");
                case '\t' -> out.append("\\t");
                default -> {
                    if (c < 0x20) {
                        out.append(String.format("\\u%04x", (int) c));
                    } else {
                        out.append(c);
                    }
                }
            }
        }
        return out.toString();
    }
}