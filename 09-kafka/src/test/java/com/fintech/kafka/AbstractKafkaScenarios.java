package com.fintech.kafka;

import com.fintech.kafka.p01_model.Topics;

import com.fintech.kafka.p01_model.PaymentEvent;
import com.fintech.kafka.p03_producer.PaymentProducer;
import com.fintech.kafka.p04_consumer.PaymentConsumer;
import com.fintech.kafka.p05_transactions.TransactionalLedgerProducer;

import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.ConsumerRecords;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.RecordMetadata;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.kafka.core.ProducerFactory;
import org.springframework.kafka.support.KafkaHeaders;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import java.util.stream.Collectors;
import java.util.stream.LongStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

/** Scenarios shared by the embedded-broker test (default) and the Testcontainers test (-Ptestcontainers). */
@ActiveProfiles("test")
abstract class AbstractKafkaScenarios {

    @Autowired PaymentProducer producer;
    @Autowired TransactionalLedgerProducer ledger;
    @Autowired PaymentConsumer consumer;
    @Autowired ProducerFactory<String, Object> producerFactory;
    @Value("${spring.kafka.bootstrap-servers}") String bootstrap;

    @BeforeEach
    void reset() { consumer.reset(); }

    @Test
    void sameKeyAlwaysLandsOnTheSamePartitionAndIsConsumedInOrder() {
        String run = UUID.randomUUID().toString().substring(0, 6);
        List<String> accounts = List.of("ACC-A-" + run, "ACC-B-" + run, "ACC-C-" + run);
        Map<String, Set<Integer>> partitions = new HashMap<>();
        for (long seq = 1; seq <= 30; seq++) {
            for (String acc : accounts) {
                RecordMetadata md = producer.send(new PaymentEvent(UUID.randomUUID().toString(), acc, BigDecimal.ONE, PaymentEvent.Type.CREDIT, seq));
                partitions.computeIfAbsent(acc, k -> new HashSet<>()).add(md.partition());
            }
        }
        partitions.values().forEach(set -> assertThat(set).hasSize(1));      // key -> exactly one partition (murmur2 hash)

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                accounts.forEach(acc -> assertThat(consumer.processed(acc)).hasSize(30)));
        for (String acc : accounts) {
            assertThat(consumer.processed(acc)).containsExactlyElementsOf(LongStream.rangeClosed(1, 30).boxed().toList()); // strict per-key order
            assertThat(consumer.partitionOf(acc)).isEqualTo(partitions.get(acc).iterator().next());
        }
        // No ordering guarantee ACROSS keys/partitions: that is the price of parallelism.
    }

    @Test
    void idempotentProducerIsConfigured() {
        Map<String, Object> cfg = producerFactory.getConfigurationProperties();
        assertThat(cfg.get(ProducerConfig.ENABLE_IDEMPOTENCE_CONFIG)).isEqualTo(true);
        assertThat(cfg.get(ProducerConfig.ACKS_CONFIG)).isEqualTo("all");
        // Broker assigns a producer id + per-partition sequence numbers; retried batches are de-duplicated server-side.
    }

    @Test
    void transientFailureIsRetriedInPlaceThenSucceeds() {
        PaymentEvent flaky = new PaymentEvent("flaky-" + UUID.randomUUID(), "ACC-FLAKY", BigDecimal.TEN, PaymentEvent.Type.DEBIT, 1);
        producer.send(flaky);
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(consumer.processed("ACC-FLAKY")).contains(1L));
        assertThat(consumer.attempts(flaky.paymentId())).isEqualTo(3);      // 1 + 2 retries from FixedBackOff(100, 2)
        assertThat(consumer.deadLetters()).noneMatch(r -> r.value().paymentId().equals(flaky.paymentId()));
    }

    @Test
    void failureInjection_poisonPillGoesToDeadLetterTopicWithDiagnosticHeaders() {
        String run = UUID.randomUUID().toString().substring(0, 6);
        PaymentEvent poison = new PaymentEvent("poison-" + run, "ACC-POISON-" + run, new BigDecimal("-5"), PaymentEvent.Type.DEBIT, 1);
        PaymentEvent good = new PaymentEvent("good-" + run, "ACC-POISON-" + run, BigDecimal.ONE, PaymentEvent.Type.DEBIT, 2);
        producer.send(poison);
        producer.send(good);

        await().atMost(Duration.ofSeconds(30)).untilAsserted(() ->
                assertThat(consumer.deadLetters()).anyMatch(r -> r.value().paymentId().equals(poison.paymentId())));
        var dlt = consumer.deadLetters().stream().filter(r -> r.value().paymentId().equals(poison.paymentId())).findFirst().orElseThrow();
        assertThat(dlt.topic()).isEqualTo(Topics.PAYMENTS_DLT);
        assertThat(header(dlt, KafkaHeaders.DLT_ORIGINAL_TOPIC)).isEqualTo(Topics.PAYMENTS);
        assertThat(header(dlt, KafkaHeaders.DLT_EXCEPTION_MESSAGE)).contains("poison pill");
        assertThat(dlt.headers().lastHeader(KafkaHeaders.DLT_ORIGINAL_OFFSET)).isNotNull();
        assertThat(consumer.attempts(poison.paymentId())).isEqualTo(1);      // IllegalArgumentException is not retryable: no pointless retries

        // The partition was not blocked: the next record on the same key was processed.
        await().atMost(Duration.ofSeconds(30)).untilAsserted(() -> assertThat(consumer.processed(good.accountId())).contains(2L));
    }

    @Test
    void failureInjection_abortedTransactionIsInvisibleToReadCommittedConsumers() {
        String run = UUID.randomUUID().toString().substring(0, 6);
        String from = "TX-FROM-" + run, to = "TX-TO-" + run;

        String committed = ledger.transfer(from, to, new BigDecimal("10"), false);
        String aborted;
        try {
            ledger.transfer(from, to, new BigDecimal("99"), true);
            throw new AssertionError("expected failure");
        } catch (IllegalStateException expected) {
            aborted = expected.getMessage();
        }
        assertThat(aborted).contains("crash");

        Set<String> readCommitted = drain("read_committed", Topics.LEDGER_DEBITS, Topics.LEDGER_CREDITS);
        Set<String> readUncommitted = drain("read_uncommitted", Topics.LEDGER_DEBITS, Topics.LEDGER_CREDITS);

        // committed transfer: debit + credit both visible; aborted one: nothing for read_committed
        assertThat(readCommitted.stream().filter(s -> s.contains(committed))).hasSize(2);
        assertThat(readCommitted.stream().filter(s -> s.contains("\"amount\":99"))).isEmpty();
        // read_uncommitted sees the aborted debit (and no credit): exactly the half-applied state transactions prevent
        assertThat(readUncommitted.stream().filter(s -> s.contains("\"amount\":99"))).hasSize(1);
    }

    private Set<String> drain(String isolation, String... topics) {
        Map<String, Object> cfg = new HashMap<>();
        cfg.put(ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, bootstrap);
        cfg.put(ConsumerConfig.GROUP_ID_CONFIG, "drain-" + isolation + "-" + UUID.randomUUID());
        cfg.put(ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest");
        cfg.put(ConsumerConfig.ISOLATION_LEVEL_CONFIG, isolation);
        cfg.put(ConsumerConfig.ENABLE_AUTO_COMMIT_CONFIG, false);
        Set<String> out = new HashSet<>();
        try (KafkaConsumer<String, String> c = new KafkaConsumer<>(cfg, new StringDeserializer(), new StringDeserializer())) {
            c.subscribe(Arrays.asList(topics));
            long deadline = System.currentTimeMillis() + 10_000;
            int quietPolls = 0;
            while (System.currentTimeMillis() < deadline && quietPolls < 3) {
                ConsumerRecords<String, String> records = c.poll(Duration.ofMillis(500));
                if (records.isEmpty()) { if (!out.isEmpty()) quietPolls++; continue; }
                quietPolls = 0;
                records.forEach(r -> out.add(r.value()));
            }
        }
        return out;
    }

    private static String header(org.apache.kafka.clients.consumer.ConsumerRecord<?, ?> r, String name) {
        var h = r.headers().lastHeader(name);
        return h == null ? null : new String(h.value(), StandardCharsets.UTF_8);
    }

    static String joined(Collection<String> c) { return c.stream().sorted().collect(Collectors.joining("\n")); }
}
