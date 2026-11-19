package ai.generalcontracts.messaging.dataexchange.config;

import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

import static org.assertj.core.api.Assertions.assertThat;

class KafkaMessagingPropertiesTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(TestConfig.class);

    @Test
    void bindsValidConfiguration() {
        runner.withPropertyValues(
                        "spring.kafka.enabled=true",
                        "spring.kafka.bootstrap-servers=broker1:9092,broker2:9092",
                        "spring.kafka.topics.contract-init=contract-init",
                        "spring.kafka.topics.contract-init-dlt=contract-init-dlt",
                        "spring.kafka.consumer.group-id=contract-init-group",
                        "spring.kafka.retry.initial-interval-ms=500",
                        "spring.kafka.retry.multiplier=3.0",
                        "spring.kafka.retry.max-attempts=4")
                .run(ctx -> {
                    assertThat(ctx).hasNotFailed();
                    var props = ctx.getBean(KafkaMessagingProperties.class);
                    assertThat(props.getBootstrapServers())
                            .containsExactly("broker1:9092", "broker2:9092");
                    assertThat(props.getTopics().getContractInit()).isEqualTo("contract-init");
                    assertThat(props.getConsumer().getGroupId()).isEqualTo("contract-init-group");
                    assertThat(props.getRetry().getMaxAttempts()).isEqualTo(4);
                    assertThat(props.getRetry().getMultiplier()).isEqualTo(3.0);
                    // Producer defaults per Story 7.3
                    assertThat(props.getProducer().getAcks()).isEqualTo("all");
                    assertThat(props.getProducer().isEnableIdempotence()).isTrue();
                    assertThat(props.getProducer().getCompressionType()).isEqualTo("snappy");
                    // Consumer defaults per Story 7.4
                    assertThat(props.getConsumer().getIsolationLevel()).isEqualTo("read_committed");
                    assertThat(props.getConsumer().isEnableAutoCommit()).isFalse();
                });
    }

    @Test
    void failsFastWhenBootstrapServersMissing() {
        runner.withPropertyValues(
                        "spring.kafka.enabled=true",
                        "spring.kafka.topics.contract-init=contract-init",
                        "spring.kafka.topics.contract-init-dlt=contract-init-dlt",
                        "spring.kafka.consumer.group-id=contract-init-group")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void failsFastWhenTopicMissing() {
        runner.withPropertyValues(
                        "spring.kafka.enabled=true",
                        "spring.kafka.bootstrap-servers=b:9092",
                        "spring.kafka.topics.contract-init-dlt=contract-init-dlt",
                        "spring.kafka.consumer.group-id=contract-init-group")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void failsFastWhenGroupIdMissing() {
        runner.withPropertyValues(
                        "spring.kafka.enabled=true",
                        "spring.kafka.bootstrap-servers=b:9092",
                        "spring.kafka.topics.contract-init=contract-init",
                        "spring.kafka.topics.contract-init-dlt=contract-init-dlt")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Test
    void failsFastWhenMaxAttemptsExceedsBound() {
        runner.withPropertyValues(
                        "spring.kafka.enabled=true",
                        "spring.kafka.bootstrap-servers=b:9092",
                        "spring.kafka.topics.contract-init=contract-init",
                        "spring.kafka.topics.contract-init-dlt=contract-init-dlt",
                        "spring.kafka.consumer.group-id=g",
                        "spring.kafka.retry.max-attempts=42")
                .run(ctx -> assertThat(ctx).hasFailed());
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(KafkaMessagingProperties.class)
    static class TestConfig {
    }
}
