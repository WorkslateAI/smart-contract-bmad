package ai.generalcontracts.startup.transfer;

import java.util.ArrayList;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * Wires operational alerting: the durable alert service with its delivery sinks
 * and the stuck-transfer sweep. The webhook sink is added only when
 * app.transfer.alerts.webhook-url is configured; the logging sink is always present
 * so alerts remain observable with zero configuration.
 */
@Configuration
@EnableScheduling
public class AlertingConfiguration {

    @Bean
    public TransferAlertService transferAlertService(
        OperationalAlertRepository alertRepository,
        LoggingAlertSink loggingSink,
        @Value("${app.transfer.alerts.webhook-url:}") String webhookUrl
    ) {
        List<AlertSink> sinks = new ArrayList<>();
        sinks.add(loggingSink);
        if (webhookUrl != null && !webhookUrl.isBlank()) {
            sinks.add(new WebhookAlertSink(webhookUrl.trim()));
        }
        return new TransferAlertService(alertRepository, sinks);
    }

    @Bean
    public StuckTransferDetector stuckTransferDetector(
        TransferInstructionRepository instructionRepository,
        TransferAlertService alertService,
        @Value("${app.transfer.alerts.stuck-threshold-minutes:30}") long stuckThresholdMinutes
    ) {
        return new StuckTransferDetector(instructionRepository, alertService, stuckThresholdMinutes);
    }
}
