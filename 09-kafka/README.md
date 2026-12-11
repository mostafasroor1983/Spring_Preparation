# 09 Kafka: transactions, retries, DLT, ordering, partitions

**Package:** `com.fintech.kafka` · **Run:** `mvn -q test -pl 09-kafka` (embedded KRaft broker) · `mvn test -pl 09-kafka -Ptestcontainers` (real broker in Docker)

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

| Topic | Code | Test |
|---|---|---|
| Ordering and partitions | key = `accountId`, 3 partitions, listener concurrency 3 | `sameKeyAlwaysLandsOnTheSamePartitionAndIsConsumedInOrder` |
| Idempotent producer | `KafkaConfig.producerFactory`: `enable.idempotence`, `acks=all` | `idempotentProducerIsConfigured` |
| Retries | `DefaultErrorHandler(FixedBackOff(100, 2))`, `IllegalStateException` retryable | `transientFailureIsRetriedInPlaceThenSucceeds` |
| Dead-letter topic | `DeadLetterPublishingRecoverer` -> `payments.DLT` + headers; `IllegalArgumentException` not retryable | `failureInjection_poisonPillGoesToDeadLetterTopic...` |
| Transactions | `TransactionalLedgerProducer.executeInTransaction`, consumer `isolation.level=read_committed` | `failureInjection_abortedTransactionIsInvisibleToReadCommittedConsumers` |

## Mental model

```
producer (key) --murmur2(key) % partitions--> partition --append-only log--> consumer group
                                                                 |-- one partition is read by exactly one consumer of a group
                                                                 |-- order is guaranteed only within a partition
```
- **Partitions** are the unit of parallelism and ordering. More partitions = more consumers, but max in-order throughput for one key is one partition.
- **Consumer groups**: each partition is owned by one member; rebalances move ownership (cooperative sticky assignor minimises disruption).
- **Delivery**: at-least-once by default (commit after processing). At-most-once if you commit before processing. Exactly-once semantics (EOS) only Kafka-to-Kafka with transactions; end-to-end you need idempotent consumers (module 07) or the outbox/inbox (module 10).
- **Retries**: blocking (in place; simple, preserves order, blocks the partition) vs non-blocking (`@RetryableTopic` retry topics; keeps the partition flowing, loses order for the retried key). Poison pills must skip retries and go straight to the DLT.
- **DLT handling**: alert, inspect headers (`kafka_dlt-exception-message`, original topic/partition/offset), fix, replay by republishing to the original topic with the original key.

## Trade-offs

| Decision | Choose when |
|---|---|
| Key by account vs by payment | Account: per-account ordering (balances). Payment: better spread, no ordering across a customer's payments. |
| `acks=all` + idempotence | Always for money. Costs latency. `acks=1` only for metrics/logs. |
| Blocking vs non-blocking retries | Blocking for short transient errors (DB hiccup); non-blocking for slow downstreams where head-of-line blocking hurts. |
| Transactions | Multi-topic atomic writes, consume-transform-produce pipelines. ~Extra latency (commit markers) and a transactional.id per producer instance. |
| Compacted topics | Current-state (balance snapshots, config) topics; keep the event log elsewhere. |

## Interview Q&A

**Q: How do you guarantee no message loss?** Producer: `acks=all`, `enable.idempotence=true`, `delivery.timeout.ms` high enough, handle the send future. Broker: `min.insync.replicas=2`, replication factor 3, `unclean.leader.election.enable=false`. Consumer: commit offsets after processing, handle rebalances (`ConsumerRebalanceListener`), idempotent processing.

**Q: Why not `enable.auto.commit=true`?** Offsets are committed on a timer regardless of processing success: a crash after commit and before processing loses records (at-most-once).

**Q: What does `isolation.level=read_committed` cost?** Consumers wait for the transaction's commit marker; the "last stable offset" lags, adding end-to-end latency roughly equal to the transaction duration.

**Q: What happens on a rebalance mid-processing?** The partition may be reassigned; your in-flight record is redelivered to the new owner: your processing must be idempotent. Use `max.poll.interval.ms` > worst-case batch processing time to avoid being kicked out.

**Q: How do you scale beyond the partition count?** Add partitions (breaks key->partition mapping for existing keys: only safe if you do not depend on history) or create a new topic with more partitions and migrate. Plan partitions for peak upfront (e.g. 30-60 for a busy payments topic).

**Q: Schema evolution?** Schema Registry with Avro/Protobuf, backward-compatible changes only (add optional fields), consumers tolerant of unknown fields; a version header for breaking changes with a parallel topic.

**Q: Kafka vs a database queue (module 06 SKIP LOCKED) vs SQS?** Kafka: replay, fan-out, ordering, high throughput, operational weight. DB queue: transactional with business data, simple, low volume. SQS: managed, no ordering (standard) or limited (FIFO), no replay.
