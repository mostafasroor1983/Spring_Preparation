# 09 Kafka: Misconceptions and Advanced Topics

> Ordering, delivery guarantees, retries, dead letters and transactions: what people assume, why it fails, a minimal fix, and the scenario that proves it. Scenarios run on an embedded broker (`EmbeddedKafkaTest`) and a real one (`KafkaContainerTest`, `-Ptestcontainers`).
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "Kafka keeps my messages in order."

**Why it fails.** Kafka orders messages **within one partition** only. Without a key, records spread across partitions, and "debit then refund" can be consumed as "refund then debit".

```java
template.send("payments", event);                         // Wrong: no key, no per-account order
template.send("payments", event.accountId(), event);      // Right: same key → same partition → same order
```

**Rule.** Key by the entity whose events must stay ordered (account id). Ordering also breaks if you add partitions later or retry on a separate retry topic.

**Proven by:** `EmbeddedKafkaTest.sameKeyAlwaysLandsOnTheSamePartitionAndIsConsumedInOrder`, `PaymentConsumerUnitTest.recordsSequencePerAccount`

### M2. "`acks=1` plus retries means no data loss and no duplicates."

**Why it fails.**
- **Loss.** With `acks=1` the leader acknowledges before followers copy the record. If the leader dies, the acknowledged record is gone.
- **Duplicates.** Retries without idempotence can write a record twice, or reorder it when several requests are in flight.

```properties
acks=1, retries=3                                                    # Wrong
acks=all, enable.idempotence=true, max.in.flight.requests.per.connection<=5,
delivery.timeout.ms >= linger.ms + request.timeout.ms                # Right (plus broker min.insync.replicas=2, RF=3)
```

**Rule.** For money use `acks=all` and an idempotent producer, with `min.insync.replicas=2` on the broker.

**Proven by:** `EmbeddedKafkaTest.idempotentProducerIsConfigured`

### M3. "Auto-commit is fine; offsets are committed after processing."

**Why it fails.** `enable.auto.commit=true` commits on a **timer**, regardless of whether your listener finished. A crash after the timer fired and before processing completed loses the record. That is at-most-once delivery without anyone choosing it.

```properties
enable.auto.commit=true                                  # Wrong
enable.auto.commit=false + ack-mode: record              # Right: the container commits after the listener returns
```

**Rule.** Commit after processing (at-least-once), and make processing idempotent (module 07).

**Proven by:** `EmbeddedKafkaTest.transientFailureIsRetriedInPlaceThenSucceeds`

### M4. "Retrying a failing message forever guarantees it eventually succeeds."

**Why it fails.** A **poison pill** (bad data, such as a negative amount) never succeeds. Blocking retries on it stop the whole partition: every later payment for those accounts waits, and lag grows without bound.

```java
new DefaultErrorHandler(new FixedBackOff(100, Long.MAX_VALUE))           // Wrong: blocks the partition forever

var handler = new DefaultErrorHandler(new DeadLetterPublishingRecoverer(template,
        (rec, ex) -> new TopicPartition(Topics.PAYMENTS_DLT, rec.partition())), new FixedBackOff(100, 2));
handler.addNotRetryableExceptions(IllegalArgumentException.class);      // Right: poison pills skip retries
```

**Rule.** Bound retries, send non-retryable errors straight to a DLT with diagnostic headers, and alert on DLT growth.

**Proven by:** `EmbeddedKafkaTest.failureInjection_poisonPillGoesToDeadLetterTopicWithDiagnosticHeaders`, `PaymentConsumerUnitTest.nonPositiveAmountIsAPoisonPill`

### M5. "The DLT name is a framework constant; I don't need to set it."

**Why it fails.** The default name changed between Spring Kafka versions (`payments.DLT` vs `payments-dlt`). After an upgrade, poison pills land in a topic nobody consumes or alerts on. The trial upgrade in this repo hit exactly this.

**Rule.** Name the DLT explicitly in the destination resolver, and have a test read from that exact topic.

**Proven by:** `KafkaContainerTest.failureInjection_poisonPillGoesToDeadLetterTopicWithDiagnosticHeaders`

### M6. "Kafka transactions make my database write and my publish atomic."

**Why it fails.** A Kafka transaction spans **Kafka partitions and offsets only**. The database commits independently, so "DB committed, publish aborted" (or the reverse) still happens.

```java
@Transactional void pay() { repo.save(p); kafkaTx.send(evt); }   // Wrong: two systems, a dual write

// Right: outbox: insert the event row in the DB transaction, relay it to Kafka afterwards (module 10)
```

**Rule.** Use Kafka transactions for multi-topic writes and consume-transform-produce, and the outbox for DB + Kafka. Consumers must use `isolation.level=read_committed`, or they will see aborted records.

**Proven by:** `EmbeddedKafkaTest.failureInjection_abortedTransactionIsInvisibleToReadCommittedConsumers`

### M7. "Every retry should be logged as an ERROR so we see problems."

**Why it fails.** Blocking retries are normal operation for transient failures. Logging each one at ERROR (the Spring Kafka default) floods alerting, so real incidents drown. This module logged four ERRORs per run for successful retries.

```java
errorHandler.setLogLevel(KafkaException.Level.WARN);   // Right: retries at WARN; exhaustion is visible on the DLT
```

**Rule.** Alert on consumer lag and DLT growth, not on individual retries.

**Proven by:** `EmbeddedKafkaTest.transientFailureIsRetriedInPlaceThenSucceeds`

---

## Advanced topics made clear

### A1. Delivery semantics, side by side

| Semantics | When the offset is committed | A crash means | Use when |
|---|---|---|---|
| At-most-once | Before processing | Lost record | Metrics you can drop |
| At-least-once | After processing | Redelivery | Default. Pair with idempotent effects |
| Exactly-once (Kafka→Kafka) | In the producer's transaction | Aborted, then retried | Stream processing pipelines |
| Effectively-once (end to end) | After processing, with dedup in the DB transaction | Redelivery skipped | Money (module 07) |

### A2. What a rebalance does to in-flight work

When a consumer joins, leaves or exceeds `max.poll.interval.ms`, partitions move. Records the old owner processed but had not yet committed are **redelivered** to the new owner. Hence the rules:
- keep processing time under the poll interval;
- prefer the cooperative sticky assignor;
- use static membership for rolling restarts;
- **always** process idempotently.

### A3. Why the transactional producer needs its own template

A transactional `ProducerFactory` (with a `transactional.id` prefix) and a plain idempotent one are different beans. `@Primary` on the plain one silently wins injection everywhere, so the "transactional" sends are not transactional. Inject the transactional template by `@Qualifier`.

---

## Takeaway

1. Ordering is per partition: key by account.
2. Use `acks=all` with idempotence, manual commits after processing, and idempotent consumers.
3. Bound retries, send poison pills to an explicitly named DLT, and alert on lag and DLT, not on retries.
4. Kafka transactions are not DB transactions. Use the outbox.
