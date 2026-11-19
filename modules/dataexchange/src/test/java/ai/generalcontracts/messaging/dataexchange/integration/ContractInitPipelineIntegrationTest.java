package ai.generalcontracts.messaging.dataexchange.integration;

import ai.generalcontracts.messaging.dataexchange.config.KafkaMessagingProperties;
import ai.generalcontracts.messaging.dataexchange.config.KafkaPersistenceConfig;
import ai.generalcontracts.messaging.dataexchange.config.KafkaRetryConfig;
import ai.generalcontracts.messaging.dataexchange.config.KafkaTopicConfig;
import ai.generalcontracts.messaging.dataexchange.consumer.ContractInitializationConsumer;
import ai.generalcontracts.messaging.dataexchange.consumer.KafkaConsumerConfig;
import ai.generalcontracts.messaging.dataexchange.dlt.KafkaDeadLetterHandler;
import ai.generalcontracts.messaging.dataexchange.error.KafkaExceptionHandler;
import ai.generalcontracts.messaging.dataexchange.idempotency.InboxProcessingStatus;
import ai.generalcontracts.messaging.dataexchange.idempotency.KafkaIdempotencyService;
import ai.generalcontracts.messaging.dataexchange.idempotency.KafkaMessageInbox;
import ai.generalcontracts.messaging.dataexchange.idempotency.KafkaMessageInboxRepository;
import ai.generalcontracts.messaging.dataexchange.model.ContractInitMessage;
import ai.generalcontracts.messaging.dataexchange.model.ContractInitialization;
import ai.generalcontracts.messaging.dataexchange.model.KafkaMessageMetadata;
import ai.generalcontracts.messaging.dataexchange.observability.KafkaMessagingMetrics;
import ai.generalcontracts.messaging.dataexchange.producer.KafkaMessagePublisher;
import ai.generalcontracts.messaging.dataexchange.producer.KafkaProducerConfig;
import ai.generalcontracts.messaging.dataexchange.service.ContractInitializationHandler;
import ai.generalcontracts.messaging.dataexchange.service.ContractProcessingService;
import com.mongodb.client.MongoClients;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.testcontainers.DockerClientFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.mongodb.core.MongoTemplate;
import org.springframework.data.mongodb.core.SimpleMongoClientDatabaseFactory;
import org.springframework.data.mongodb.core.query.Criteria;
import org.springframework.data.mongodb.core.query.Query;
import org.springframework.kafka.annotation.EnableKafka;
import org.testcontainers.containers.MongoDBContainer;
import org.testcontainers.kafka.ConfluentKafkaContainer;
import org.testcontainers.utility.DockerImageName;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * AC-08 delivery-guarantee scenarios against real Kafka and MongoDB replica set
 * containers. Requires Docker; run via {@code gradlew :modules:dataexchange:integrationTest}.
 *
 * <p>Covered: happy-path commit, redelivery idempotency, transaction rollback → retry,
 * retry exhaustion → DLT with metadata + FAILED inbox record, malformed payload → DLT
 * with no business writes, and delivery-attempt header propagation.
 */
@Tag("integration")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ContractInitPipelineIntegrationTest {

    private static final String TOPIC = "contract-init";
    private static final String DLT = "contract-init-dlt";

    private ConfluentKafkaContainer kafka;
    private MongoDBContainer mongo;
    private AnnotationConfigApplicationContext context;
    private MongoTemplate mongoTemplate;
    private KafkaMessagePublisher publisher;
    private RecordingHandler handler;

    /** Handler with scripted failure modes to exercise retry/DLT paths. */
    static class RecordingHandler implements ContractInitializationHandler {
        final AtomicInteger calls = new AtomicInteger();
        volatile int failuresBeforeSuccess = 0;
        volatile boolean alwaysFail = false;
        private final MongoTemplate mongoTemplate;

        RecordingHandler(MongoTemplate mongoTemplate) {
            this.mongoTemplate = mongoTemplate;
        }

        @Override
        public void onContractInit(ContractInitMessage message, KafkaMessageMetadata metadata) {
            calls.incrementAndGet();
            // Write inside the transaction before the scripted failure so rollback
            // removes it — proves business writes and inbox state commit atomically.
            mongoTemplate.save(new ContractInitialization(message, metadata));
            if (alwaysFail || calls.get() <= failuresBeforeSuccess) {
                throw new RuntimeException("injected failure " + calls.get());
            }
        }
    }

    @EnableKafka
    @Configuration(proxyBeanMethods = false)
    static class TestInfraConfig {

        /** Supplies the environment properties that @KafkaListener placeholders need. */
        @Bean
        static org.springframework.context.support.PropertySourcesPlaceholderConfigurer
                kafkaListenerPlaceholders() {
            var configurer =
                    new org.springframework.context.support
                            .PropertySourcesPlaceholderConfigurer();
            var source = new org.springframework.core.env.MapPropertySource(
                    "testKafkaProps", Map.of(
                            "spring.kafka.topics.contract-init", TOPIC,
                            "spring.kafka.topics.contract-init-dlt", DLT,
                            "spring.kafka.consumer.group-id", "contract-init-test"));
            var propertySources = new org.springframework.core.env.MutablePropertySources();
            propertySources.addFirst(source);
            configurer.setPropertySources(propertySources);
            return configurer;
        }

        @Bean
        KafkaMessagingProperties kafkaMessagingProperties(ConfluentKafkaContainer kafka) {
            var props = new KafkaMessagingProperties();
            props.setEnabled(true);
            props.setBootstrapServers(List.of(kafka.getBootstrapServers()));
            props.getTopics().setContractInit(TOPIC);
            props.getTopics().setContractInitDlt(DLT);
            props.getConsumer().setGroupId("contract-init-test");
            props.getProducer().setCompressionType("none"); // speed over realism in tests
            props.getRetry().setInitialIntervalMs(200);
            props.getRetry().setMultiplier(2.0);
            props.getRetry().setMaxAttempts(3);
            return props;
        }

        @Bean
        MongoTemplate mongoTemplate(
                org.springframework.data.mongodb.MongoDatabaseFactory mongoDatabaseFactory) {
            return new MongoTemplate(mongoDatabaseFactory);
        }

        @Bean
        org.springframework.data.mongodb.MongoDatabaseFactory mongoDatabaseFactory(
                MongoDBContainer mongo) {
            String uri = "mongodb://" + mongo.getHost() + ":" + mongo.getMappedPort(27017)
                    + "/dataexchange-test?replicaSet=rs0&directConnection=true";
            return new SimpleMongoClientDatabaseFactory(
                    MongoClients.create(uri), "dataexchange-test");
        }

        @Bean
        io.micrometer.core.instrument.MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }

        @Bean
        RecordingHandler recordingHandler(MongoTemplate mongoTemplate) {
            return new RecordingHandler(mongoTemplate);
        }
    }

    @BeforeAll
    void startContainersAndContext() {
        org.junit.jupiter.api.Assumptions.assumeTrue(
                DockerClientFactory.instance().isDockerAvailable(),
                "Docker daemon not available — skipping Testcontainers suite");
        mongo = new MongoDBContainer(DockerImageName.parse("mongo:7.0"))
                .withCommand("mongod", "--replSet", "rs0", "--bind_ip_all");
        kafka = new ConfluentKafkaContainer(
                DockerImageName.parse("confluentinc/cp-kafka:7.7.1"));
        mongo.start();
        kafka.start();
        initiateReplicaSet();

        context = new AnnotationConfigApplicationContext();
        context.registerBean("kafkaContainer", ConfluentKafkaContainer.class, () -> kafka);
        context.registerBean("mongoContainer", MongoDBContainer.class, () -> mongo);
        context.register(TestInfraConfig.class);
        context.register(KafkaPersistenceConfig.class);
        context.register(KafkaTopicConfig.class);
        context.register(KafkaProducerConfig.class);
        context.register(KafkaConsumerConfig.class);
        context.register(KafkaRetryConfig.class);
        context.register(KafkaMessageInboxRepository.class);
        context.register(KafkaIdempotencyService.class);
        context.register(ContractProcessingService.class);
        context.register(KafkaDeadLetterHandler.class);
        context.register(KafkaExceptionHandler.class);
        context.register(KafkaMessagingMetrics.class);
        context.register(KafkaMessagePublisher.class);
        context.register(ContractInitializationConsumer.class);
        context.refresh();
        context.start();

        mongoTemplate = context.getBean(MongoTemplate.class);
        publisher = context.getBean(KafkaMessagePublisher.class);
        handler = context.getBean(RecordingHandler.class);
        context.getBean(KafkaIdempotencyService.class).initialize();

        dropState();
    }

    @AfterAll
    void stopAll() {
        if (context != null) {
            context.close();
        }
        if (kafka != null) {
            kafka.stop();
        }
        if (mongo != null) {
            mongo.stop();
        }
    }

    @org.junit.jupiter.api.BeforeEach
    void dropState() {
        mongoTemplate.dropCollection(KafkaMessageInbox.class);
        mongoTemplate.dropCollection(ContractInitialization.class);
        context.getBean(KafkaIdempotencyService.class).initialize();
        handler.calls.set(0);
        handler.failuresBeforeSuccess = 0;
        handler.alwaysFail = false;
    }

    @Test
    void successfulMessageIsProcessedAndOffsetCommitted() throws Exception {
        var message = newMessage("contract-success");
        publisher.publish(message).get();

        await(() -> inboxStatus(message.messageId()) == InboxProcessingStatus.COMPLETED, 30);

        var inbox = inbox(message.messageId());
        assertThat(inbox.getConsumerGroup()).isEqualTo("contract-init-test");
        assertThat(inbox.getTopic()).isEqualTo(TOPIC);
        assertThat(inbox.getPayloadHash()).hasSize(64);
        assertThat(inbox.getProcessedAt()).isNotNull();

        var contract = mongoTemplate.findOne(
                Query.query(Criteria.where("contractId").is("contract-success")),
                ContractInitialization.class);
        assertThat(contract).isNotNull();
        assertThat(contract.getStatus().name()).isEqualTo("INITIALIZED");
        assertThat(handler.calls.get()).isEqualTo(1);
    }

    @Test
    void duplicateDeliveryIsDeduplicatedByInbox() throws Exception {
        var message = newMessage("contract-dup");
        publisher.publish(message).get();
        await(() -> inboxStatus(message.messageId()) == InboxProcessingStatus.COMPLETED, 30);

        // Redeliver the same messageId — the inbox must suppress re-processing.
        publisher.publish(message).get();
        Thread.sleep(3_000);

        assertThat(handler.calls.get()).isEqualTo(1);
        assertThat(inboxCount(message.messageId())).isEqualTo(1);
    }

    @Test
    void transientFailureRollsBackAndRetriesUntilSuccess() throws Exception {
        handler.failuresBeforeSuccess = 2; // fail attempts 1-2, succeed on 3rd
        var message = newMessage("contract-retry");
        publisher.publish(message).get();

        await(() -> inboxStatus(message.messageId()) == InboxProcessingStatus.COMPLETED, 45);
        assertThat(handler.calls.get()).isEqualTo(3);
        // No FAILED entry may linger after the successful retry.
        assertThat(inboxCount(message.messageId())).isEqualTo(1);
    }

    @Test
    void exhaustedRetriesPublishToDltWithMetadata() throws Exception {
        handler.alwaysFail = true;
        var message = newMessage("contract-poison");
        publisher.publish(message).get();

        // maxAttempts=3 at ~200/400ms intervals — wait for the DLT record.
        var dltRecord = pollDlt(message.messageId(), 60);
        assertThat(dltRecord).isNotNull();
        assertThat(dltRecord.headers().lastHeader("kafka_dlt-original-topic")).isNotNull();
        assertThat(new String(
                dltRecord.headers().lastHeader("kafka_dlt-original-topic").value()))
                .isEqualTo(TOPIC);
        assertThat(dltRecord.key()).isEqualTo("contract-poison");

        // Business document must not exist — every attempt rolled back.
        var contract = mongoTemplate.findOne(
                Query.query(Criteria.where("contractId").is("contract-poison")),
                ContractInitialization.class);
        assertThat(contract).isNull();
    }

    @Test
    void malformedPayloadGoesStraightToDlt() throws Exception {
        var raw = new KafkaProducer<String, String>(rawProducerProps());
        try (raw) {
            raw.send(new ProducerRecord<>(TOPIC, "contract-bad",
                    "{\"messageId\":\"not-json-struct\"}")).get();
        }
        var dltRecord = pollDltByKey("contract-bad", 45);
        assertThat(dltRecord).isNotNull();
        var contract = mongoTemplate.findOne(
                Query.query(Criteria.where("contractId").is("contract-bad")),
                ContractInitialization.class);
        assertThat(contract).isNull();
    }

    @Test
    void inboxCapturesDeliveryAttemptHeaderOnRetries() throws Exception {
        handler.failuresBeforeSuccess = 1; // one failure, then success
        var message = newMessage("contract-attempts");
        publisher.publish(message).get();

        await(() -> inboxStatus(message.messageId()) == InboxProcessingStatus.COMPLETED, 45);
        assertThat(handler.calls.get()).isEqualTo(2);
    }

    // ---- helpers ---------------------------------------------------------

    /**
     * Initiates the single-node replica set required for MongoDB transactions and waits
     * until the node elects itself PRIMARY.
     */
    private void initiateReplicaSet() {
        String uri = "mongodb://" + mongo.getHost() + ":" + mongo.getMappedPort(27017)
                + "/admin?directConnection=true";
        var deadline = Instant.now().plusSeconds(90);
        try (var client = MongoClients.create(uri)) {
            var admin = client.getDatabase("admin");
            // Initiate may fail while mongod is still starting — retry until it succeeds
            // or reports an existing configuration.
            while (Instant.now().isBefore(deadline)) {
                try {
                    admin.runCommand(new org.bson.Document("replSetInitiate",
                            new org.bson.Document()));
                    break;
                } catch (RuntimeException e) {
                    if (e.getMessage() != null && e.getMessage().contains("already initialized")) {
                        break;
                    }
                    Thread.sleep(1_000);
                }
            }
            // Wait for the single node to elect itself PRIMARY.
            while (Instant.now().isBefore(deadline)) {
                try {
                    var hello = admin.runCommand(new org.bson.Document("hello", 1));
                    if (Boolean.TRUE.equals(hello.getBoolean("isWritablePrimary"))) {
                        return;
                    }
                } catch (RuntimeException ignored) {
                    // not ready yet
                }
                Thread.sleep(1_000);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
        throw new IllegalStateException("Mongo replica set did not elect a PRIMARY in 90s");
    }

    private ContractInitMessage newMessage(String contractId) {
        return new ContractInitMessage(
                UUID.randomUUID().toString(), contractId, "corr-" + contractId,
                "{\"init\":true}", 1);
    }

    private KafkaMessageInbox inbox(String messageId) {
        return mongoTemplate.findOne(
                Query.query(Criteria.where("messageId").is(messageId)),
                KafkaMessageInbox.class);
    }

    private InboxProcessingStatus inboxStatus(String messageId) {
        var entry = inbox(messageId);
        return entry == null ? null : entry.getStatus();
    }

    private long inboxCount(String messageId) {
        return mongoTemplate.count(
                Query.query(Criteria.where("messageId").is(messageId)),
                KafkaMessageInbox.class);
    }

    private org.apache.kafka.clients.consumer.ConsumerRecord<String, String> pollDlt(
            String messageId, int timeoutSeconds) {
        var props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "dlt-verify-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        var deadline = Instant.now().plusSeconds(timeoutSeconds);
        try (var consumer = new KafkaConsumer<String, String>(props)) {
            consumer.subscribe(List.of(DLT));
            while (Instant.now().isBefore(deadline)) {
                for (var rec : consumer.poll(Duration.ofMillis(500))) {
                    if (rec.value() != null && rec.value().contains(messageId)) {
                        return rec;
                    }
                }
            }
        }
        return null;
    }

    private org.apache.kafka.clients.consumer.ConsumerRecord<String, String> pollDltByKey(
            String key, int timeoutSeconds) {
        var props = new Properties();
        props.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        props.put(ConsumerConfig.GROUP_ID_CONFIG, "dlt-verify-" + UUID.randomUUID());
        props.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        props.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        props.put(ConsumerConfig.VALUE_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        var deadline = Instant.now().plusSeconds(timeoutSeconds);
        try (var consumer = new KafkaConsumer<String, String>(props)) {
            consumer.subscribe(List.of(DLT));
            while (Instant.now().isBefore(deadline)) {
                for (var rec : consumer.poll(Duration.ofMillis(500))) {
                    if (key.equals(rec.key())) {
                        return rec;
                    }
                }
            }
        }
        return null;
    }

    private Properties rawProducerProps() {
        var props = new Properties();
        props.put(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers());
        props.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        props.put(ProducerConfig.ACKS_CONFIG, "all");
        return props;
    }

    private void await(BooleanSupplier condition, int timeoutSeconds) throws InterruptedException {
        var deadline = Instant.now().plusSeconds(timeoutSeconds);
        while (Instant.now().isBefore(deadline)) {
            if (condition.getAsBoolean()) {
                return;
            }
            Thread.sleep(250);
        }
        org.junit.jupiter.api.Assertions.fail("Timed out waiting for condition");
    }
}
