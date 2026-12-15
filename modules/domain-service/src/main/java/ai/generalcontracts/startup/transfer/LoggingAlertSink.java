package ai.generalcontracts.startup.transfer;

import org.apache.commons.logging.Log;
import org.apache.commons.logging.LogFactory;
import org.springframework.stereotype.Component;

/**
 * Default delivery channel: structured warning logs carrying only correlation
 * identifiers. Always available so alerts are observable even without a
 * configured external channel.
 */
@Component
public class LoggingAlertSink implements AlertSink {
    private static final Log LOG = LogFactory.getLog(LoggingAlertSink.class);

    @Override
    public void deliver(OperationalAlert alert) {
        LOG.warn(
            "transfer-alert type=" + alert.getAlertType()
                + " instructionId=" + alert.getInstructionId()
                + " correlationId=" + alert.getCorrelationId()
                + " status=" + alert.getStatus()
                + " reasonCode=" + alert.getReasonCode()
                + " occurredAt=" + alert.getOccurredAt()
        );
    }
}
