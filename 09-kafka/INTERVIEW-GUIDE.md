# 09 Kafka: Interview Guide

> Partitions and ordering, consumer groups and rebalances, idempotent producers, delivery semantics, blocking retries, dead-letter topics, Kafka transactions and `read_committed`, embedded KRaft vs Testcontainers.
> Code: `com.fintech.kafka` · Run: `mvn -q test -pl 09-kafka` (embedded KRaft) · `mvn test -Ptestcontainers -pl 09-kafka` (real broker)

---

## 1. The 60-second pitch

Kafka is a **partitioned, replicated, append-only log**:

- **Ordering** holds only within a partition. Key by account id, so one account's events stay ordered.
- **Parallelism** equals the number of partitions.
- **Durability** comes from `acks=all` + `min.insync.replicas=2` + replication factor 3.
- **Delivery is at-least-once.** Make consumers idempotent.
- **Failures:**
  - Transient ones are retried in place.
  - Poison pills skip retries and go to a **DLT** with diagnostic headers.
- **Transactions** give atomic multi-topic writes. `read_committed` consumers never see aborted data.

This module tests every one of these against a real (embedded) broker.

---

## 2. Core concepts in depth

### 2.1 Architecture

```
Producer ──key──▶ partitioner: murmur2(key) % numPartitions ──▶ topic "payments" [P0][P1][P2]
                                                                     │ leader + followers (ISR)
Consumer group "ledger": C1←P0, C2←P1, C3←P2   (each partition → exactly one member)
Offsets committed to __consumer_offsets; position = next record to read
KRaft (Kafka 3.3+): controller quorum replaces ZooKeeper for metadata
```

| Term | Meaning |
|---|---|
| Partition | An ordered, immutable log. The unit of ordering, parallelism and replication. |
| Offset | A record's position in its partition |
| ISR | In-sync replicas. `acks=all` waits for all of them. |
| `min.insync.replicas` | The minimum ISR size needed to accept `acks=all` writes |
| High watermark | The last offset replicated to the whole ISR. Consumers only read up to it. |
| LSO | Last stable offset. `read_committed` consumers read only up to the first open transaction. |
| Consumer lag | Log end offset minus committed offset. **The** key metric. |

### 2.2 Ordering (`sameKeyAlwaysLandsOnTheSamePartitionAndIsConsumedInOrder`)

- The key is `accountId`, so all of one account's events go to one partition and are consumed in order.
- `factory.setConcurrency(3)` gives one thread per partition: parallel across accounts, ordered within one account.
- **Ordering breaks** when:
  - you add partitions (the key→partition mapping changes)
  - non-blocking retries run (a retried record goes to a retry topic while later records continue)
  - an `async` send runs with `max.in.flight > 1` and **no** idempotence, so a retry can reorder records
  - you parallelise inside a partition without per-key ordering (Confluent Parallel Consumer can do this safely)

### 2.3 Idempotent producer (`idempotentProducerIsConfigured`)

```java
enable.idempotence=true, acks=all, max.in.flight.requests.per.connection<=5,
retries=MAX, delivery.timeout.ms=30000 (>= linger.ms + request.timeout.ms)
```

The broker assigns a producer id (PID) and tracks a sequence number per partition. Duplicates from producer retries are dropped, and order is preserved. Kafka 3.0+ enables this by default.

**Gotcha found while building:** `delivery.timeout.ms` must be ≥ `linger.ms + request.timeout.ms`, or the producer refuses to start.

### 2.4 Delivery semantics

| Semantics | How | Risk |
|---|---|---|
| At-most-once | Commit the offset, then process | A crash loses records |
| At-least-once (default here) | Process, then commit (`enable.auto.commit=false`, the container commits after the listener returns) | A crash redelivers, so make consumers idempotent |
| Exactly-once (Kafka→Kafka) | Transactions: consume, produce and commit offsets atomically (`sendOffsetsToTransaction`) | Only within Kafka |
| Effectively-once end-to-end | At-least-once + an idempotent effect (dedup table in the same DB transaction, module 07/10) | Needs a dedup store |

### 2.5 Error handling: retries and DLT

```java
var recoverer    = new DeadLetterPublishingRecoverer(kafkaTemplate);           // → "payments.DLT", same partition
var errorHandler = new DefaultErrorHandler(recoverer, new FixedBackOff(100, 2)); // 2 retries, 100 ms apart
errorHandler.addNotRetryableExceptions(IllegalArgumentException.class);         // poison pills skip retries
```

| Test | Shows |
|---|---|
| `transientFailureIsRetriedInPlaceThenSucceeds` | An `IllegalStateException` fails twice, then succeeds. Order is preserved. |
| `failureInjection_poisonPillGoesToDeadLetterTopicWithDiagnosticHeaders` | A non-positive amount throws `IllegalArgumentException` and goes straight to the DLT. Headers: `kafka_dlt-exception-message`, `-fqcn`, `-original-topic`, `-original-partition`, `-original-offset`. |

**Blocking vs non-blocking retries:**

| | Blocking (`DefaultErrorHandler`) | Non-blocking (`@RetryableTopic`) |
|---|---|---|
| How | Seek back and retry in the same partition | Publish to `topic-retry-1000`, `-retry-5000`, ... then the DLT |
| Order | Preserved | Lost for retried records |
| Partition flow | Blocked while retrying | Keeps flowing |
| Use for | Short transient failures (DB blip) | Slow downstreams (PSP down for minutes) |

**Deserialisation errors:** wrap the deserialiser in `ErrorHandlingDeserializer`, or the consumer loops forever on a bad record.

**DLT operations:**
1. Alert on DLT growth.
2. Triage with the headers.
3. Fix the code or data.
4. **Replay** by republishing to the original topic with the original key, idempotently.

### 2.6 Transactions (`TransactionalLedgerProducer`)

```java
transactionalKafkaTemplate.executeInTransaction(t -> {
    t.send("ledger.debits",  key, debit);
    t.send("ledger.credits", key, credit);
    if (fail) throw new IllegalStateException();   // → abort: neither record visible to read_committed
    return null;
});
```

- `transactional.id` prefix `ledger-tx-`. The transaction coordinator fences "zombie" producers that share a `transactional.id` using an epoch.
- Commit markers are written to every partition involved. `read_committed` consumers skip aborted records (`failureInjection_abortedTransactionIsInvisibleToReadCommittedConsumers`).
- **Cost:** extra round trips, and consumer latency of about the transaction duration, because the LSO waits for the commit.
- **Not a DB transaction.** "DB commit + Kafka send" is still a dual write. Use the outbox (module 10).

**Gotchas found while building:**
- Two `KafkaTemplate`s and two `ProducerFactory`s. The `@Primary` beans hijacked injection, so the transactional ones need an explicit `@Qualifier`.
- When simulating a crash after a send, call `flush()` before the crash. Otherwise the record never left the client buffer, and the test proves nothing.

### 2.7 Rebalances

- Triggers: a member joins or leaves, the member's session times out, `max.poll.interval.ms` is exceeded (processing too slow), or partitions change.
- **Eager** (stop the world) vs **cooperative sticky** (incremental). Use `CooperativeStickyAssignor`.
- **Static membership** (`group.instance.id`) avoids rebalances on rolling restarts.
- In-flight records from a revoked partition are redelivered to the new owner, so processing must be idempotent.

### 2.8 Testing

- **`EmbeddedKafkaTest`:** `@EmbeddedKafka(kraft = true)`, a broker in the JVM, fast, no Docker. The Kafka server artifacts are pinned to 3.6.1 to match `kafka-clients`.
- **`KafkaContainerTest`:** a real broker image under `-Ptestcontainers`.
- Both extend **`AbstractKafkaScenarios`**, so the same scenarios run against both.
- **`PaymentConsumerUnitTest`:** pure logic, no broker.

---

## 3. Code map

| File | Concept |
|---|---|
| `Topics` | Names and partition count (3) |
| `KafkaConfig` | Topics, idempotent and transactional producer factories, `read_committed` consumer, error handler + DLT, concurrency |
| `PaymentProducer` | Keyed sends, handles the send future |
| `PaymentConsumer` | `@KafkaListener`, per-account sequence check, poison pill on a non-positive amount |
| `TransactionalLedgerProducer` | `executeInTransaction` across two topics |
| `PaymentEvent` | Record payload (JSON) |

---

## 4. Pitfalls

1. **`enable.auto.commit=true`.** Offsets are committed on a timer regardless of success, which is effectively at-most-once.
2. **`acks=1` for money.** A leader crash before replication loses acknowledged writes.
3. **`unclean.leader.election.enable=true`.** An out-of-sync replica becomes leader, and data is lost.
4. **Ignoring the send future.** Failures disappear.
5. **Slow processing beyond `max.poll.interval.ms`.** The consumer is kicked out, triggers a rebalance storm, and records are redelivered.
6. **Poison pills retried forever.** The partition is blocked and lag grows without bound.
7. **Too few partitions.** Throughput cannot scale. Adding partitions later breaks key ordering for existing keys.
8. **Large messages.** Put the payload in S3 and send a pointer (claim-check pattern).
9. **Kafka transactions taken to mean DB + Kafka atomicity.** They do not give you that.

---

## 5. Interview Q&A

### Fundamentals

**Q1. How does Kafka guarantee ordering?**
Only within a partition. Records with the same key go to the same partition (murmur2 hash mod partition count), and one consumer per group reads a partition sequentially.

**Q2. What is a consumer group?**
A set of consumers sharing a group id. Each partition is assigned to exactly one member. Adding consumers beyond the partition count leaves them idle. Different groups each get all records (pub/sub).

**Q3. What does `acks=all` mean?**
The leader acknowledges only after every in-sync replica has the record. Combined with `min.insync.replicas=2` and RF=3, an acknowledged write survives one broker failure.

**Q4. What is consumer lag, and why monitor it?**
The difference between the latest offset and the group's committed offset. Rising lag means consumers cannot keep up, or are stuck on a poison pill. It is the primary SLO signal for async pipelines.

**Q5. What is a DLT?**
A dead-letter topic where records that cannot be processed are sent after retries (or immediately for non-retryable errors), with headers describing the failure. The main topic keeps flowing.

### Intermediate

**Q6. How do you prevent message loss end to end?**
- **Producer:** `acks=all`, idempotence, sufficient `delivery.timeout.ms`, handle send failures.
- **Broker:** RF=3, `min.insync.replicas=2`, no unclean leader election.
- **Consumer:** manual commits after processing, idempotent processing, and correct rebalance handling.

**Q7. How does the idempotent producer work?**
The broker assigns a producer id. The producer numbers each batch per partition. The broker rejects duplicate or out-of-order sequence numbers, so retries never create duplicates and order is kept with up to 5 in-flight requests.

**Q8. Explain Kafka exactly-once semantics.**
Idempotent producers plus transactions. The consume-transform-produce loop writes output records *and* the consumer offsets in one transaction. `read_committed` consumers see only committed results. It applies to Kafka→Kafka only. External side effects need idempotency.

**Q9. Blocking or non-blocking retries?**
Blocking for brief transient errors when per-key order matters. Non-blocking (retry topics with increasing delays) when downstream outages are long and blocking would stall the whole partition. You give up ordering for the retried keys.

**Q10. What triggers a rebalance, and how do you minimise the impact?**
Membership changes, session or poll timeouts, and topic changes. Use the cooperative sticky assignor and static membership. Keep processing under `max.poll.interval.ms` (smaller `max.poll.records`). Commit on revocation.

**Q11. How do you handle schema evolution?**
A Schema Registry with Avro or Protobuf and BACKWARD (or FULL) compatibility. Make only additive optional fields, never reuse field numbers, keep consumers tolerant, and use a new topic for breaking changes.

### Senior

**Q12. Design the event backbone for a payments platform.**
- **Topics per domain event** (`payments.initiated`, `.settled`), keyed by account or payment id, 30–60 partitions sized for peak.
- **Durability:** RF=3, `min.insync.replicas=2`.
- **Producers:** publish through the outbox (CDC with Debezium) for DB consistency.
- **Consumers:** idempotent, with an inbox table.
- **Failures:** retry topics plus a DLT with replay tooling.
- **Data:** a schema registry, and compacted topics for current-state snapshots.
- **Security:** ACLs and mTLS or SASL.
- **Observability:** lag-based SLOs and autoscaling on lag (KEDA), plus tiered storage for long retention and replay.

**Q13. You need per-account ordering but one account generates 50% of the traffic.**
That partition becomes the bottleneck. Options:
- Sub-key the account (`account#bucket`) when operations are commutative (credits).
- Process that account with a dedicated consumer optimised for batching.
- Accept the ordering only where it matters: debits ordered, credits commutative.

**Q14. How would you replay a day of events to rebuild a projection?**
Create a new consumer group (or reset offsets by timestamp with `kafka-consumer-groups --reset-offsets --to-datetime`) writing into a new projection table. Run idempotently, catch up, then switch reads. Retention must cover the window, possibly with tiered storage or the event store as the source.

**Q15. Kafka vs RabbitMQ vs SQS vs a DB queue?**

| Option | Strengths | Weaknesses |
|---|---|---|
| Kafka | Durable log, replay, high throughput, ordering per partition, multiple consumer groups | Heavier operations |
| RabbitMQ | Flexible routing, per-message acks, priorities | No replay |
| SQS | Managed and simple | FIFO is limited, no replay |
| DB `SKIP LOCKED` queue | Transactional with business data | Low volume only |

### Scenario

**Q16. Consumer lag on `payments` has been climbing for 20 minutes.**
1. Is one partition stuck (a poison pill with infinite retries) or are all of them lagging?
2. Check consumer errors, rebalance logs and processing time per record (downstream latency).
3. Fixes:
   - Send poison pills to the DLT.
   - Scale consumers, up to the partition count.
   - Optimise the processing (batch the DB writes).
   - Shed non-critical work.
4. Keep autoscaling on lag for the future.

**Q17. Duplicate payments were processed after a deploy.**
A rebalance during the rolling restart redelivered in-flight records, and the consumer was not idempotent. Fix it with an inbox table that stores the event id in the same transaction as the effect. Reduce rebalances with static membership and graceful shutdown that commits offsets.

**Q18. A record cannot be deserialised, and the consumer is in a tight error loop.**
Without `ErrorHandlingDeserializer`, the failure happens in `poll()`, before the listener runs, so the record is never skipped. Configure `ErrorHandlingDeserializer`. The error handler then receives a `DeserializationException` and sends the raw bytes to the DLT.

---

## 6. Hands-on drills

1. Switch to `@RetryableTopic(attempts = "3", backoff = @Backoff(1000))` and write a test showing that order is lost for the retried key.
2. Add `ErrorHandlingDeserializer` and send raw invalid JSON. Assert it reaches the DLT.
3. Implement consume-transform-produce with `sendOffsetsToTransaction` (or a `KafkaTransactionManager` on the container).
4. Write a DLT replayer that republishes with the original key and a `replayed=true` header.
