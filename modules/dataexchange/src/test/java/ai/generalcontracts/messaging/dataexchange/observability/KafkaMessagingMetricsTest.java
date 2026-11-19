package ai.generalcontracts.messaging.dataexchange.observability;

import ai.generalcontracts.messaging.dataexchange.model.KafkaMessageMetadata;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaMessagingMetricsTest {

    private SimpleMeterRegistry registry;
    private KafkaMessagingMetrics metrics;
    private final KafkaMessageMetadata metadata = new KafkaMessageMetadata(
            "contract-init", 0, 1L, Instant.now(), 1, "g");

    @BeforeEach
    void setUp() {
        registry = new SimpleMeterRegistry();
        metrics = new KafkaMessagingMetrics(registry);
    }

    @Test
    void processedIncrementsCounterWithTopicTag() {
        metrics.onProcessed(metadata);
        assertThat(registry.get("kafka.consumer.messages")
                .tags("status", "processed", "topic", "contract-init").counter().count())
                .isEqualTo(1.0);
    }

    @Test
    void duplicateIncrementsCounter() {
        metrics.onDuplicate();
        assertThat(registry.get("kafka.consumer.messages")
                .tags("status", "duplicate").counter().count()).isEqualTo(1.0);
    }

    @Test
    void retryAndDeadLetteredCarryExceptionTag() {
        metrics.onRetry(new IllegalStateException("x"), metadata);
        metrics.onDeadLettered(new IllegalStateException("x"), metadata);

        assertThat(registry.get("kafka.consumer.retries")
                .tags("exception", "illegalstateexception").counter().count()).isEqualTo(1.0);
        assertThat(registry.get("kafka.consumer.messages")
                .tags("status", "dead_lettered").counter().count()).isEqualTo(1.0);
    }

    @Test
    void processingTimerRecordsOutcome() {
        var sample = metrics.startProcessingTimer();
        metrics.stopProcessingTimer(sample, true);
        assertThat(registry.get("kafka.consumer.processing_time")
                .tags("outcome", "success").timer().count()).isEqualTo(1);
    }
}
