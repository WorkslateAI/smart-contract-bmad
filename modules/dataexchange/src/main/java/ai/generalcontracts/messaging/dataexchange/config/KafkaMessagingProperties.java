package ai.generalcontracts.messaging.dataexchange.config;

import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;

import java.util.List;

/**
 * Externalized Kafka messaging configuration under the {@code spring.kafka} namespace.
 *
 * <p>The entire feature is gated behind {@code spring.kafka.enabled}. When enabled, mandatory
 * settings such as {@code bootstrap-servers}, the contract initialization topic, and the
 * consumer group are validated at startup so a misconfigured deployment fails fast instead
 * of discovering missing values at runtime.
 */
@Validated
@ConfigurationProperties(prefix = "spring.kafka")
public class KafkaMessagingProperties {

    /**
     * Master switch for the Kafka data-exchange feature. When {@code false} or absent, none
     * of the messaging beans are registered.
     */
    private boolean enabled = false;

    @NotNull
    private List<@NotBlank String> bootstrapServers;

    @Valid
    private final Topics topics = new Topics();

    @Valid
    private final Producer producer = new Producer();

    @Valid
    private final Consumer consumer = new Consumer();

    @Valid
    private final Retry retry = new Retry();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(boolean enabled) {
        this.enabled = enabled;
    }

    public List<String> getBootstrapServers() {
        return bootstrapServers;
    }

    public void setBootstrapServers(List<String> bootstrapServers) {
        this.bootstrapServers = bootstrapServers;
    }

    public Topics getTopics() {
        return topics;
    }

    public Producer getProducer() {
        return producer;
    }

    public Consumer getConsumer() {
        return consumer;
    }

    public Retry getRetry() {
        return retry;
    }

    public static class Topics {

        /** Topic carrying contract initialization messages. */
        @NotBlank
        private String contractInit;

        /** Dead-letter topic for exhausted contract initialization records. */
        @NotBlank
        private String contractInitDlt;

        @Min(1)
        private int partitions = 1;

        @Min(1)
        private short replicationFactor = 1;

        public String getContractInit() {
            return contractInit;
        }

        public void setContractInit(String contractInit) {
            this.contractInit = contractInit;
        }

        public String getContractInitDlt() {
            return contractInitDlt;
        }

        public void setContractInitDlt(String contractInitDlt) {
            this.contractInitDlt = contractInitDlt;
        }

        public int getPartitions() {
            return partitions;
        }

        public void setPartitions(int partitions) {
            this.partitions = partitions;
        }

        public short getReplicationFactor() {
            return replicationFactor;
        }

        public void setReplicationFactor(short replicationFactor) {
            this.replicationFactor = replicationFactor;
        }
    }

    public static class Producer {

        /** Producer ack level; {@code all} is required for idempotent delivery. */
        @NotBlank
        private String acks = "all";

        @Min(0)
        private int retries = 3;

        @Min(1)
        private long maxInFlightRequestsPerConnection = 5;

        /** Whether Kafka producer idempotence is enabled. */
        private boolean enableIdempotence = true;

        /** Codec used for producer compression (none, gzip, snappy, lz4, zstd). */
        @NotBlank
        private String compressionType = "snappy";

        /** Optional transactional id prefix; null disables producer transactions. */
        private String transactionalIdPrefix;

        public String getAcks() {
            return acks;
        }

        public void setAcks(String acks) {
            this.acks = acks;
        }

        public int getRetries() {
            return retries;
        }

        public void setRetries(int retries) {
            this.retries = retries;
        }

        public long getMaxInFlightRequestsPerConnection() {
            return maxInFlightRequestsPerConnection;
        }

        public void setMaxInFlightRequestsPerConnection(long maxInFlightRequestsPerConnection) {
            this.maxInFlightRequestsPerConnection = maxInFlightRequestsPerConnection;
        }

        public boolean isEnableIdempotence() {
            return enableIdempotence;
        }

        public void setEnableIdempotence(boolean enableIdempotence) {
            this.enableIdempotence = enableIdempotence;
        }

        public String getCompressionType() {
            return compressionType;
        }

        public void setCompressionType(String compressionType) {
            this.compressionType = compressionType;
        }

        public String getTransactionalIdPrefix() {
            return transactionalIdPrefix;
        }

        public void setTransactionalIdPrefix(String transactionalIdPrefix) {
            this.transactionalIdPrefix = transactionalIdPrefix;
        }
    }

    public static class Consumer {

        /** Consumer group used for the contract initialization listener. */
        @NotBlank
        private String groupId;

        /** Offset reset strategy for a consumer group without committed offsets. */
        @NotBlank
        private String autoOffsetReset = "earliest";

        /** Kafka read isolation level. */
        @NotBlank
        private String isolationLevel = "read_committed";

        /** Whether the consumer may auto-commit offsets; must stay false for manual acks. */
        private boolean enableAutoCommit = false;

        @Min(1)
        private int maxPollRecords = 50;

        @Min(1)
        private int concurrency = 1;

        public String getGroupId() {
            return groupId;
        }

        public void setGroupId(String groupId) {
            this.groupId = groupId;
        }

        public String getAutoOffsetReset() {
            return autoOffsetReset;
        }

        public void setAutoOffsetReset(String autoOffsetReset) {
            this.autoOffsetReset = autoOffsetReset;
        }

        public String getIsolationLevel() {
            return isolationLevel;
        }

        public void setIsolationLevel(String isolationLevel) {
            this.isolationLevel = isolationLevel;
        }

        public boolean isEnableAutoCommit() {
            return enableAutoCommit;
        }

        public void setEnableAutoCommit(boolean enableAutoCommit) {
            this.enableAutoCommit = enableAutoCommit;
        }

        public int getMaxPollRecords() {
            return maxPollRecords;
        }

        public void setMaxPollRecords(int maxPollRecords) {
            this.maxPollRecords = maxPollRecords;
        }

        public int getConcurrency() {
            return concurrency;
        }

        public void setConcurrency(int concurrency) {
            this.concurrency = concurrency;
        }
    }

    public static class Retry {

        /** First retry delay for transient failures. */
        @Min(1)
        private long initialIntervalMs = 1_000;

        /** Multiplier applied to each subsequent retry interval. */
        private double multiplier = 2.0;

        /** Maximum number of delivery attempts before a record is routed to the DLT. */
        @Min(1)
        @Max(10)
        private int maxAttempts = 5;

        /** Fully-qualified exception class names that are always retried. */
        private List<String> retryableExceptions = List.of();

        /** Fully-qualified exception class names that are never retried. */
        private List<String> notRetryableExceptions = List.of(
                "ai.generalcontracts.messaging.dataexchange.error.InvalidContractMessageException"
        );

        public long getInitialIntervalMs() {
            return initialIntervalMs;
        }

        public void setInitialIntervalMs(long initialIntervalMs) {
            this.initialIntervalMs = initialIntervalMs;
        }

        public double getMultiplier() {
            return multiplier;
        }

        public void setMultiplier(double multiplier) {
            this.multiplier = multiplier;
        }

        public int getMaxAttempts() {
            return maxAttempts;
        }

        public void setMaxAttempts(int maxAttempts) {
            this.maxAttempts = maxAttempts;
        }

        public List<String> getRetryableExceptions() {
            return retryableExceptions;
        }

        public void setRetryableExceptions(List<String> retryableExceptions) {
            this.retryableExceptions = retryableExceptions;
        }

        public List<String> getNotRetryableExceptions() {
            return notRetryableExceptions;
        }

        public void setNotRetryableExceptions(List<String> notRetryableExceptions) {
            this.notRetryableExceptions = notRetryableExceptions;
        }
    }
}
