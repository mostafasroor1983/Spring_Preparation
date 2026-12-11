# 10 Outbox + CDC, inbox dedup, sagas

**Package:** `com.fintech.outbox` · **Run:** `mvn -q test -pl 10-outbox-saga`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

| Pattern | Code | Test |
|---|---|---|
| Transactional outbox | `TransferService.requestTransfer` writes business row + `outbox` row in one tx | `outboxRowIsWrittenAtomicallyWithTheBusinessChange` |
| Polling relay (at-least-once) | `OutboxRelay.relayOnce` | `relayPublishesInSequenceOrder...`, crash-after-publish injection |
| CDC alternative | `p04_cdc/CdcOutboxRouter` (Debezium envelope -> message) | `cdcEnvelopeFromDebeziumIsRoutedLikeTheRelayWould` |
| Inbox dedup | `p05_inbox/InboxRepository` + `NotificationConsumer` (inbox insert + effect in one tx) | relay crash and broker duplicate injections |
| Orchestrated saga | `p06_saga_orchestration/TransferSagaOrchestrator` with persisted `saga_instances`, resume, compensation | happy path, step failure, insufficient funds, crash + resume |
| Choreographed saga | `p07_saga_choreography/ChoreographedTransferSaga` (two "services" reacting to events) | event chain, compensation via `CreditFailed` |

## The dual-write problem and its fix

Writing to the DB and then publishing to Kafka are two systems: a crash between them leaves state without event (or event without state). The outbox makes the event part of the DB transaction; a relay/CDC moves it to the broker afterwards, **at least once**. Consumers therefore de-duplicate with an inbox keyed by message id (per consumer group), and record the inbox row in the same transaction as their effect.

```
[tx] insert transfer; insert outbox(evt)  [commit]
          |                                   relay/CDC: publish(evt) ; mark published   (crash here => duplicate)
          v
   consumer: [tx] insert inbox(evt.id, me) -> dup? skip : do effect  [commit]
```

Relay vs CDC: polling is trivial and portable; CDC (Debezium) has lower latency and no table polling but adds Kafka Connect, WAL retention and connector operations. Both need an outbox retention job.

## Orchestration vs choreography

| | Orchestration | Choreography |
|---|---|---|
| Control | Central coordinator with explicit steps and compensations | Each service reacts to events |
| Visibility | Saga state in one table; easy to resume, monitor, time out | Implicit flow; need correlation ids and a saga-log projection |
| Coupling | Coordinator knows all participants | Services know events, not each other; easy to add listeners |
| Risk | Coordinator becomes a god service | Cyclic dependencies, hard-to-reason failure paths |
| Fit | Money movement with strict compensation, few steps, SLAs | Loosely coupled side effects (notifications, analytics) |

Rules for both: every step and compensation **idempotent**; compensations can themselves fail (retry with backoff, then park for manual intervention); use **semantic locks** (`reserved` column) instead of DB locks across steps; add **timeouts** (a step that never answers must eventually compensate).

## Interview Q&A

**Q: Why not Kafka transactions for DB + Kafka?** Kafka transactions span Kafka topics only; the DB is not a participant. The outbox puts the "publish intent" into the DB transaction instead.

**Q: How do you order outbox events?** The identity `seq` column orders within one database; the relay publishes in `seq` order with the aggregate id as the Kafka key, so per-aggregate order survives partitioning. With multiple relay instances use SKIP LOCKED batches or a single leader (module 11).

**Q: What is the difference between the inbox table and Kafka's exactly-once?** Kafka EOS de-duplicates Kafka-to-Kafka; the inbox de-duplicates the *effect in your database* and works with any transport and across restarts.

**Q: How do you clean the outbox?** Delete rows published more than N days ago (keep enough for replay/debugging); with CDC you can delete immediately after insert, Debezium still sees the insert in the log.

**Q: What about a saga step that is not compensable (money already sent to another bank)?** Use a pivot step: do all compensable/retriable steps first, then the irreversible one last, and make everything after it retriable (never compensating).

**Q: How does a saga handle a crash mid-compensation?** The state `COMPENSATING` with the current step is persisted before each compensation runs; on resume the orchestrator continues compensating from that step. Compensations are idempotent, so repeating one is harmless.
