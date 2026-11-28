package com.fintech.kafka.p02_config;

import com.fintech.kafka.p01_model.PaymentEvent;

import com.fintech.kafka.p01_model.Topics;

import org.apache.kafka.common.TopicPartition;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.springframework.boot.autoconfigure.kafka.KafkaProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.kafka.config.ConcurrentKafkaListenerContainerFactory;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.*;
import org.springframework.kafka.listener.DeadLetterPublishingRecoverer;
import org.springframework.kafka.KafkaException;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.kafka.support.serializer.JsonDeserializer;
import org.springframework.kafka.support.serializer.JsonSerializer;
import org.springframework.util.backoff.FixedBackOff;

import java.util.Map;

/**
 * Two producers: an idempotent one for plain events, and a transactional one for atomic multi-topic writes.
 * One consumer factory with read_committed isolation and a DefaultErrorHandler that retries in place and
 * finally dead-letters the record.
 */
@Configuration
public class KafkaConfig {

    @Bean NewTopic payments() { return TopicBuilder.name(Topics.PAYMENTS).partitions(Topics.PARTITIONS).replicas(1).build(); }
    @Bean NewTopic paymentsDlt() { return TopicBuilder.name(Topics.PAYMENTS_DLT).partitions(Topics.PARTITIONS).replicas(1).build(); }
    @Bean NewTopic ledgerDebits() { return TopicBuilder.name(Topics.LEDGER_DEBITS).partitions(1).replicas(1).build(); }
    @Bean NewTopic ledgerCredits() { return TopicBuilder.name(Topics.LEDGER_CREDITS).partitions(1).replicas(1).build(); }

    /** Idempotent producer: acks=all, retries, max.in.flight<=5 with sequence numbers => no duplicates, no reordering. */
    @Bean
    @Primary
    public ProducerFactory<String, Object> producerFactory(KafkaProperties props) {
        Map<String, Object> cfg = props.buildProducerProperties(null);
        cfg.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        cfg.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        cfg.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        cfg.put(ProducerConfig.ACKS_CONFIG, "all");
        cfg.put(ProducerConfig.MAX_IN_FLIGHT_REQUESTS_PER_CONNECTION, 5);
        cfg.put(ProducerConfig.REQUEST_TIMEOUT_MS_CONFIG, 10_000);
        cfg.put(ProducerConfig.DELIVERY_TIMEOUT_MS_CONFIG, 30_000); // must be >= linger.ms + request.timeout.ms
        cfg.put(ProducerConfig.LINGER_MS_CONFIG, 5);
        cfg.remove(ProducerConfig.TRANSACTIONAL_ID_CONFIG);
        return new DefaultKafkaProducerFactory<>(cfg);
    }

    @Bean
    @Primary
    public KafkaTemplate<String, Object> kafkaTemplate(ProducerFactory<String, Object> pf) {
        return new KafkaTemplate<>(pf);
    }

    /** Transactional producer: a transactional.id prefix turns on exactly-once writes across topics/partitions. */
    @Bean
    public ProducerFactory<String, Object> transactionalProducerFactory(KafkaProperties props) {
        Map<String, Object> cfg = props.buildProducerProperties(null);
        cfg.put(ProducerConfig.KEY_SERIALIZER_CLASS_CONFIG, StringSerializer.class);
        cfg.put(ProducerConfig.VALUE_SERIALIZER_CLASS_CONFIG, JsonSerializer.class);
        cfg.put(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG, true);
        cfg.put(ProducerConfig.ACKS_CONFIG, "all");
        DefaultKafkaProducerFactory<String, Object> pf = new DefaultKafkaProducerFactory<>(cfg);
        pf.setTransactionIdPrefix("ledger-tx-");
        return pf;
    }

    @Bean
    public KafkaTemplate<String, Object> transactionalKafkaTemplate(
            @org.springframework.beans.factory.annotation.Qualifier("transactionalProducerFactory") ProducerFactory<String, Object> transactionalProducerFactory) {
        return new KafkaTemplate<>(transactionalProducerFactory);
    }

    @Bean
    public ConsumerFactory<String, PaymentEvent> consumerFactory(KafkaProperties props) {
        Map<String, Object> cfg = props.buildConsumerProperties(null);
        cfg.put(ConsumerConfig.KEY_DESERIALIZER_CLASS_CONFIG, StringDeserializer.class);
        cfg.put(ConsumerConfig.ISOLATION_LEVEL_CONFIG, "read_committed");   // never see aborted transactional writes
        cfg.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        cfg.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);           // the container commits after the listener returns
        cfg.put(ConsumerConfig.MAX_POLL_RECORDS_CONFIG, 50);
        JsonDeserializer<PaymentEvent> value = new JsonDeserializer<>(PaymentEvent.class, false);
        return new DefaultKafkaConsumerFactory<>(cfg, new StringDeserializer(), value);
    }

    /**
     * Blocking retries (2 retries, 100 ms apart) then publish to {@code <topic>.DLT} on the same partition, with
     * headers carrying the exception and the original topic/partition/offset.
     */
    @Bean
    public ConcurrentKafkaListenerContainerFactory<String, PaymentEvent> kafkaListenerContainerFactory(
            ConsumerFactory<String, PaymentEvent> consumerFactory, KafkaTemplate<String, Object> kafkaTemplate) {
        var factory = new ConcurrentKafkaListenerContainerFactory<String, PaymentEvent>();
        factory.setConsumerFactory(consumerFactory);
        factory.setConcurrency(Topics.PARTITIONS);      // one thread per partition: parallelism without losing per-key order
        // Name the DLT explicitly: the framework default changed between Spring Kafka versions ("<topic>.DLT" vs "<topic>-dlt"),
        // and a silent rename means poison pills land in a topic nobody consumes or alerts on.
        var recoverer = new DeadLetterPublishingRecoverer(kafkaTemplate,
                (record, ex) -> new TopicPartition(Topics.PAYMENTS_DLT, record.partition()));
        var errorHandler = new DefaultErrorHandler(recoverer, new FixedBackOff(100L, 2L));
        errorHandler.addNotRetryableExceptions(IllegalArgumentException.class); // poison pills skip retries
        // Each blocking retry is signalled by a "Seek to current" exception that the container logs at ERROR by default.
        // A transient failure that is about to be retried is not an incident: log it at WARN. Exhausted retries are
        // still visible, because the record lands on the DLT (alert on DLT growth, not on retry noise).
        errorHandler.setLogLevel(KafkaException.Level.WARN);
        factory.setCommonErrorHandler(errorHandler);
        return factory;
    }
}
