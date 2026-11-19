package ai.generalcontracts.messaging.dataexchange.config;

import ai.generalcontracts.messaging.dataexchange.dlt.KafkaDeadLetterHandler;
import ai.generalcontracts.messaging.dataexchange.error.KafkaExceptionHandler;
import ai.generalcontracts.messaging.dataexchange.observability.KafkaMessagingMetrics;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.listener.DefaultErrorHandler;

/**
 * Wires the {@link DefaultErrorHandler} that backs the listener container: exponential
 * retry from {@link KafkaRetryPolicy}, configurable exception classification, retry
 * logging/metrics on every failed attempt, and DLT recovery on exhaustion.
 */
@Configuration(proxyBeanMethods = false)
public class KafkaRetryConfig {

    private static final Logger log = LoggerFactory.getLogger(KafkaRetryConfig.class);

    @Bean
    public DefaultErrorHandler kafkaErrorHandler(
            KafkaMessagingProperties properties,
            KafkaDeadLetterHandler deadLetterHandler,
            KafkaExceptionHandler exceptionHandler,
            KafkaMessagingMetrics metrics) {

        var retry = properties.getRetry();
        var backOff = KafkaRetryPolicy.exponential(
                retry.getInitialIntervalMs(), retry.getMultiplier(), retry.getMaxAttempts());

        var handler = new DefaultErrorHandler(deadLetterHandler, backOff);

        // Configurable classification on top of the non-retryable defaults.
        applyClassification(handler, retry);

        handler.setRetryListeners((record, ex, deliveryAttempt) -> {
            exceptionHandler.logRetryableFailure(record, ex, deliveryAttempt);
            metrics.onRetry(ex, ai.generalcontracts.messaging.dataexchange
                    .model.KafkaMessageMetadata.from(
                            (ConsumerRecord<String, ?>) record,
                            properties.getConsumer().getGroupId()));
        });

        log.info("Kafka error handler configured event=errorhandler.config initialIntervalMs={} "
                        + "multiplier={} maxAttempts={} notRetryable={}",
                retry.getInitialIntervalMs(), retry.getMultiplier(), retry.getMaxAttempts(),
                retry.getNotRetryableExceptions());

        return handler;
    }

    private static void applyClassification(DefaultErrorHandler handler,
                                            KafkaMessagingProperties.Retry retry) {
        for (String className : retry.getRetryableExceptions()) {
            resolve(className).ifPresent(clazz -> handler.addRetryableExceptions(clazz));
        }
        for (String className : retry.getNotRetryableExceptions()) {
            resolve(className).ifPresent(clazz -> handler.addNotRetryableExceptions(clazz));
        }
    }

    @SuppressWarnings("unchecked")
    private static java.util.Optional<Class<? extends Exception>> resolve(String className) {
        try {
            Class<?> clazz = Class.forName(className);
            if (!Exception.class.isAssignableFrom(clazz)) {
                log.warn("Configured exception class {} is not an Exception; ignored", className);
                return java.util.Optional.empty();
            }
            return java.util.Optional.of((Class<? extends Exception>) clazz);
        } catch (ClassNotFoundException e) {
            log.warn("Configured exception class {} not found; ignored", className);
            return java.util.Optional.empty();
        }
    }
}
