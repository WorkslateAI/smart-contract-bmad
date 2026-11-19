package ai.generalcontracts.messaging.dataexchange.error;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaExceptionHandlerTest {

    private final KafkaExceptionHandler handler = new KafkaExceptionHandler();

    @Test
    void schemaViolationsAreNonRetryable() {
        assertThat(handler.isRetryable(new InvalidContractMessageException("bad"))).isFalse();
        assertThat(handler.isRetryable(new IllegalArgumentException("bad"))).isFalse();
    }

    @Test
    void wrappedSchemaViolationIsNonRetryable() {
        var wrapped = new MessageProcessingException("wrap",
                new InvalidContractMessageException("bad"));
        assertThat(handler.isRetryable(wrapped)).isFalse();
    }

    @Test
    void transientFailuresAreRetryable() {
        assertThat(handler.isRetryable(new RuntimeException("mongo down"))).isTrue();
        assertThat(handler.isRetryable(new MessageProcessingException("transient"))).isTrue();
    }

    @Test
    void extractsMessageIdFromContractMessage() {
        var message = new ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage(
                "b2c74b1f-7a3f-4a0f-9d31-1a4f5c8b4b2a", "c", "k", "{}", 1);
        var record = new ConsumerRecord<>("contract-init", 0, 1L, "key", message);
        assertThat(handler.messageIdOf(record))
                .isEqualTo("b2c74b1f-7a3f-4a0f-9d31-1a4f5c8b4b2a");
    }

    @Test
    void returnsNullMessageIdForUnknownPayload() {
        var record = new ConsumerRecord<String, Object>("t", 0, 0L, "k", "raw");
        assertThat(handler.messageIdOf(record)).isNull();
    }
}
