package ai.generalcontracts.messaging.dataexchange.observability;

import ai.generalcontracts.messaging.dataexchange.model.KafkaMessageMetadata;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.util.Locale;
import java.util.concurrent.TimeUnit;

/**
 * Micrometer metrics for the Kafka messaging pipeline. Tag values are deliberately
 * low-cardinality: status, reason class, and topic — never message ids or payloads.
 */
@Component
public class KafkaMessagingMetrics {

    private final MeterRegistry registry;

    public KafkaMessagingMetrics(MeterRegistry registry) {
        this.registry = registry;
    }

    public void onProcessed(KafkaMessageMetadata metadata) {
        counter("kafka.consumer.messages", "status", "processed", "topic", safeTopic(metadata))
                .increment();
    }

    public void onDuplicate() {
        counter("kafka.consumer.messages", "status", "duplicate").increment();
    }

    public void onRetry(Throwable throwable, KafkaMessageMetadata metadata) {
        counter("kafka.consumer.retries",
                "exception", simpleName(throwable),
                "topic", safeTopic(metadata)).increment();
    }

    public void onDeadLettered(Throwable throwable, KafkaMessageMetadata metadata) {
        counter("kafka.consumer.messages",
                "status", "dead_lettered",
                "exception", simpleName(throwable),
                "topic", safeTopic(metadata)).increment();
    }

    public void onDltPublishFailure(Throwable throwable) {
        counter("kafka.dlt.publish_failures", "exception", simpleName(throwable)).increment();
    }

    public Timer.Sample startProcessingTimer() {
        return Timer.start(registry);
    }

    public void stopProcessingTimer(Timer.Sample sample, boolean success) {
        if (sample != null) {
            sample.stop(registry.timer("kafka.consumer.processing_time",
                    "outcome", success ? "success" : "failure"));
        }
    }

    private Counter counter(String name, String... tags) {
        return registry.counter(name, tags);
    }

    private static String safeTopic(KafkaMessageMetadata metadata) {
        return metadata == null || metadata.topic() == null ? "unknown" : metadata.topic();
    }

    private static String simpleName(Throwable throwable) {
        if (throwable == null) {
            return "unknown";
        }
        return throwable.getClass().getSimpleName()
                .toLowerCase(Locale.ROOT);
    }
}
