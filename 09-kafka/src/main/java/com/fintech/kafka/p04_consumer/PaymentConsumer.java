package com.fintech.kafka.p04_consumer;

import com.fintech.kafka.p01_model.PaymentEvent;
import com.fintech.kafka.p01_model.Topics;

import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

@Service
public class PaymentConsumer {

    private static final Logger log = LoggerFactory.getLogger(PaymentConsumer.class);

    /** Per-account sequence of processed events, in processing order. */
    private final Map<String, List<Long>> processedByAccount = new ConcurrentHashMap<>();
    private final Map<String, Integer> partitionByAccount = new ConcurrentHashMap<>();
    private final Map<String, AtomicInteger> attemptsByPayment = new ConcurrentHashMap<>();
    private final List<ConsumerRecord<String, PaymentEvent>> deadLetters = new CopyOnWriteArrayList<>();

    @KafkaListener(topics = Topics.PAYMENTS, groupId = "payments-processor")
    public void onPayment(ConsumerRecord<String, PaymentEvent> record) {
        PaymentEvent e = record.value();
        attemptsByPayment.computeIfAbsent(e.paymentId(), k -> new AtomicInteger()).incrementAndGet();
        process(e, record.partition());
    }

    /** Pure processing logic, unit-testable without Kafka. */
    void process(PaymentEvent e, int partition) {
        if (e.amount() == null || e.amount().signum() <= 0) {
            throw new IllegalArgumentException("poison pill: non-positive amount in " + e.paymentId()); // not retryable
        }
        if ("ACC-FLAKY".equals(e.accountId()) && attempts(e.paymentId()) < 3) {
            throw new IllegalStateException("transient downstream failure");                           // retryable
        }
        processedByAccount.computeIfAbsent(e.accountId(), k -> new CopyOnWriteArrayList<>()).add(e.sequence());
        partitionByAccount.merge(e.accountId(), partition, (old, now) -> {
            if (old != now) log.error("account {} seen on partitions {} and {}", e.accountId(), old, now);
            return now;
        });
    }

    @KafkaListener(topics = Topics.PAYMENTS_DLT, groupId = "payments-dlt-monitor")
    public void onDeadLetter(ConsumerRecord<String, PaymentEvent> record) {
        deadLetters.add(record);
    }

    public int attempts(String paymentId) { return attemptsByPayment.getOrDefault(paymentId, new AtomicInteger()).get(); }
    public List<Long> processed(String accountId) { return processedByAccount.getOrDefault(accountId, List.of()); }
    public Integer partitionOf(String accountId) { return partitionByAccount.get(accountId); }
    public List<ConsumerRecord<String, PaymentEvent>> deadLetters() { return deadLetters; }
    public void reset() { processedByAccount.clear(); partitionByAccount.clear(); attemptsByPayment.clear(); deadLetters.clear(); }
}
