# 10 Outbox, Inbox and Sagas: Interview Guide

> The dual-write problem, the transactional outbox, polling relay vs CDC (Debezium), inbox de-duplication, orchestrated and choreographed sagas, compensation, and crash recovery.
> Code: `com.fintech.outbox` · Run: `mvn -q test -pl 10-outbox-saga`

---

## 1. The 60-second pitch

"Save to the DB, then publish to Kafka" is a **dual write**. A crash between the two leaves state without an event, or an event without state. The fix has three parts:

1. **Outbox.** Insert the event into an `outbox` table *in the same DB transaction* as the business change.
2. **Relay or CDC.** Move outbox rows to the broker afterwards, **at least once**.
3. **Inbox.** Consumers record the message id in the same transaction as their effect, so duplicates are skipped.

Multi-step business flows across services are **sagas**:

- **Orchestrated:** a coordinator with persisted state, used for money.
- **Choreographed:** services react to events, used for loosely coupled side effects.

Both rely on idempotent steps and compensations.

---

## 2. Core concepts in depth

### 2.1 The dual-write problem

```
@Transactional
void transfer() {
   repo.save(transfer);          // DB
   kafka.send(event);            // broker  ← not part of the DB tx
}
```

| Failure point | Result |
|---|---|
| Send succeeds, DB commit fails | Event for a transfer that does not exist |
| DB commits, process dies before send | Transfer with no event. Downstream never knows. |
| Send inside `@TransactionalEventListener(AFTER_COMMIT)` | Better, but a crash after commit and before send still loses the event |

Kafka transactions do not help, because the DB is not a participant.

### 2.2 Transactional outbox (`TransferService.requestTransfer`)

```sql
BEGIN;
  INSERT INTO transfers (...);
  INSERT INTO outbox (seq IDENTITY, id UUID, aggregate_type, aggregate_id, event_type, payload, published_at NULL);
COMMIT;
```

`outboxRowIsWrittenAtomicallyWithTheBusinessChange` shows that a rollback removes both rows.

### 2.3 Polling relay (`OutboxRelay`)

```
loop every 500 ms:
  rows = SELECT ... WHERE published_at IS NULL ORDER BY seq LIMIT 100
  for row: broker.publish(msg(row.id, topic, key = aggregateId, payload)); markPublished(row.id)
```

- **Order.** Rows are published in `seq` order with key = aggregate id, so per-aggregate order survives Kafka partitioning (`relayPublishesInSequenceOrderAndMarksRows`).
- **At-least-once.** A crash after publish and before mark republishes the row (`failureInjection_relayCrashAfterPublishCausesRedeliveryWhichTheInboxDeduplicates`).
- **Multiple relay instances** need disjoint claims (`FOR UPDATE SKIP LOCKED`, module 06) or a single leader (ShedLock or lease, module 11). Otherwise you get duplicates and reordering.
- **Retention.** Delete published rows older than N days.

### 2.4 CDC alternative (`p04_cdc/CdcOutboxRouter`)

Debezium tails the WAL or binlog, sees outbox `INSERT`s, and publishes them. It uses the Outbox Event Router SMT, which routes by `aggregate_type`, keys by `aggregate_id`, and puts the payload in the value.

| | Polling relay | CDC (Debezium) |
|---|---|---|
| Latency | The poll interval | Near real time |
| DB load | Repeated queries and index scans | Log reading |
| Infrastructure | None | Kafka Connect, connector operations, replication slot / WAL retention |
| Ordering | `seq` order | Commit order in the log |
| Cleanup | Delete after publish | Can delete immediately after insert. The log still has it. |

`cdcEnvelopeFromDebeziumIsRoutedLikeTheRelayWould` parses a Debezium envelope (`before`, `after`, `op`, `source`) and produces the same message the relay would.

**Danger:** an abandoned PostgreSQL replication slot keeps WAL forever and fills the disk. Monitor slot lag.

### 2.5 Inbox (`InboxRepository`, `NotificationConsumer`)

```sql
BEGIN;
  INSERT INTO inbox (message_id, consumer) VALUES (?, 'notifications');  -- PK conflict ⇒ duplicate ⇒ skip
  ...effect...
COMMIT;
```

- The key is `(message_id, consumer)`, so each consumer group de-duplicates independently.
- It handles relay duplicates and broker redeliveries (`failureInjection_brokerRedeliveryIsAlsoDeduplicated`).
- It works across restarts and any transport. That is the difference from Kafka EOS.
- Retention must exceed the maximum redelivery window.

### 2.6 Orchestrated saga (`TransferSagaOrchestrator`)

```
saga_instances(id, state, current_step, payload, updated_at)

STARTED → DEBITED (reserve funds) → CREDITED → COMPLETED
                ↘ failure ↘
                 COMPENSATING (step n..1, persisted before each) → COMPENSATED
```

| Test | Shows |
|---|---|
| `orchestrationHappyPath` | All steps complete |
| `orchestrationCompensatesWhenAStepFails` | The credit fails, so the debit is refunded |
| `orchestrationRejectsInsufficientFundsBeforeAnyCredit` | Validate early, before any irreversible step |
| `failureInjection_orchestratorCrashIsResumedFromPersistedState` | Kill it mid-saga. `resume()` continues from `current_step`. |

### 2.7 Choreographed saga (`ChoreographedTransferSaga`)

```
TransferRequested → (debit service) → Debited → (credit service) → Credited ✔
                                             ↘ CreditFailed → (debit service) → DebitReversed
```

`choreographyHappyPathEmitsTheExpectedEventChain` and `failureInjection_choreographyCompensatesThroughEvents`.

### 2.8 Orchestration vs choreography

| | Orchestration | Choreography |
|---|---|---|
| Control flow | Explicit, in one place | Emergent from event subscriptions |
| Monitoring and timeouts | Easy (saga table) | Needs correlation ids plus a saga-log projection |
| Coupling | The coordinator knows all participants | Participants know only events |
| Failure reasoning | Simple | Hard as the number of steps grows. Watch for cyclic event chains. |
| Use for | Money movement, SLAs, many compensations | Notifications, analytics, loosely coupled reactions |

### 2.9 Saga design rules

- **Idempotent steps and compensations,** keyed by `(saga_id, step)`.
- **Semantic locks.** Use a `reserved`/`PENDING` status instead of DB locks held across steps.
- **Timeouts.** A participant that never answers eventually triggers compensation.
- **Pivot step.** Put compensable steps first, the irreversible one (an external bank transfer) next, then only retriable steps after it.
- **Compensation can fail.** Retry with backoff, then park the saga for manual handling, and alert.
- **Isolation counter-measures.** Commutative updates, re-reading values before acting, and ordering steps by risk.

---

## 3. Code map

| Package | Classes | Tests |
|---|---|---|
| `p01_broker` | `MessageBroker` (in-memory, can redeliver), `Message` | both |
| `p02_outbox` | `OutboxRepository`, `OutboxRelay`, `RelaySchedulingConfig` | `OutboxInboxTest` |
| `p03_domain` | `TransferService`, `AccountRepository` | `OutboxInboxTest` |
| `p04_cdc` | `CdcOutboxRouter` | `cdcEnvelopeFromDebezium...` |
| `p05_inbox` | `InboxRepository`, `NotificationConsumer` | `OutboxInboxTest` |
| `p06_saga_orchestration` | `TransferSagaOrchestrator`, `SagaRepository` | `SagaTest` |
| `p07_saga_choreography` | `ChoreographedTransferSaga` | `SagaTest` |

---

## 4. Pitfalls

1. **Publishing from `@TransactionalEventListener` and calling it an outbox.** A crash after commit loses the event.
2. **Multiple relay instances without coordination.** Duplicates and broken ordering.
3. **Relay keyed randomly.** Per-aggregate ordering is lost across partitions.
4. **No outbox cleanup.** Table bloat, and slow relay queries.
5. **An inbox in a different transaction from the effect.**
6. **Sagas without persisted state.** A crash forgets which compensations are due.
7. **Synchronous chains of HTTP calls disguised as a saga.** No durability, so partial failures are lost.

---

## 5. Interview Q&A

### Fundamentals

**Q1. What is the dual-write problem?**
Updating two systems, such as a DB and a broker, without a shared transaction. Any crash between the writes leaves them inconsistent.

**Q2. How does the transactional outbox solve it?**
The event is written as a row in the same DB transaction as the state change, so both commit or neither does. A separate process publishes outbox rows to the broker afterwards.

**Q3. What delivery guarantee does an outbox relay give?**
At-least-once. A crash after publishing but before marking the row causes a republish. Consumers must de-duplicate.

**Q4. What is an inbox table?**
A table of processed message ids (per consumer). It is inserted in the same transaction as the consumer's effect, and a primary-key conflict means "already processed".

**Q5. What is a saga?**
A long-running business transaction made of local transactions across services. Each has a compensating action that semantically undoes it on failure.

### Intermediate

**Q6. Polling relay or CDC?**
Polling is simple and portable, with seconds of latency and some DB load. CDC is real-time and puts no polling load on the table, but it needs Kafka Connect and Debezium operations, plus replication slots. Start with polling, and move to CDC when latency or volume demands it.

**Q7. How do you keep event order with an outbox?**
Use a monotonic `seq` and publish in that order. Key messages by aggregate id, so Kafka keeps per-aggregate order. Use a single active relay, or partition-aware relays. Global order across aggregates is neither guaranteed nor usually needed.

**Q8. Orchestration or choreography for a cross-border payment?**
Orchestration. There are strict compensations (release the FX hold, refund), timeouts and SLAs, auditors want to see the saga state, and there are several participants (compliance, FX, ledger, correspondent bank). Choreography fits the side effects: notifications, rewards, analytics.

**Q9. What happens if a compensation fails?**
Retry it with backoff, because compensations are idempotent. After N attempts, set the saga to `FAILED_NEEDS_ATTENTION`, alert operations, and provide tooling to complete it manually. Never silently drop it.

**Q10. What is a semantic lock?**
An application-level marker, such as `status = PENDING` or a `reserved_amount` column, that tells other transactions a saga is in progress. It replaces DB locks, which cannot span services or long durations.

### Senior

**Q11. Design money movement between the wallet service and the ledger service.**
1. The wallet service creates a `transfer` row (`PENDING`) plus an outbox `TransferRequested` event, in one transaction.
2. The relay or CDC publishes it to Kafka, keyed by account.
3. The ledger consumer checks the inbox, posts the double entry plus an outbox `TransferPosted`, in one transaction.
4. The wallet consumer handles `TransferPosted` by marking the transfer `COMPLETED`. On `TransferRejected`, it releases the hold.
5. Every step is idempotent by `transfer_id`. A timeout job compensates transfers stuck in `PENDING`. Reconciliation compares both sides daily.

**Q12. How do you make a saga observable?**
- A saga table with state, current step and timestamps.
- A correlation id across all messages and traces (module 14).
- Metrics: started, completed, compensated, stuck per step.
- Alerts on age-in-state.
- An admin UI to view, retry and force-complete.

For choreography, build the same view as a projection of events.

**Q13. Explain the pivot transaction.**
In a saga, the pivot is the go/no-go point after which the saga can only move forward. Steps before it are compensable. Steps after it must be retriable, because they are guaranteed to succeed eventually. Put irreversible actions, such as sending money via SWIFT, at the pivot.

**Q14. Outbox at scale: 5k events per second?**
- Partition the outbox by aggregate hash, with one relay per partition.
- Or use CDC.
- Batch publishes, and use async sends with idempotent producers.
- Index on `(published_at, seq)` or use a partial index `WHERE published_at IS NULL`.
- Delete in batches or drop time partitions.
- Monitor outbox age (oldest unpublished row) as the key SLI.

### Scenario

**Q15. Customers are not getting notification emails, but transfers are fine.**
1. Check outbox age. Is the relay running? Is it on a leader that died? Is it stuck on a bad row?
2. Check consumer lag and the DLT for the notification topic.
3. Check inbox inserts. Is the effect failing after the insert, and rolling back?
4. Fix the stuck item, and add alerts on outbox age and consumer lag.

**Q16. After a failover, some events were published twice and the warehouse double-counted.**
The relay crashed between publish and mark, which is expected under at-least-once. The warehouse consumer lacks idempotency. Fix it by de-duplicating on event id (MERGE/UPSERT on the key, or an inbox), and include the event id in every message.

**Q17. The orchestrator pod was killed mid-saga. What happens?**
On restart, a recovery job finds sagas not in a terminal state, and not updated for N seconds, and calls `resume()`. It continues from the persisted `current_step`. Because steps are idempotent, re-executing the step that was in flight is safe (`failureInjection_orchestratorCrashIsResumedFromPersistedState`).

---

## 6. Hands-on drills

1. Make `OutboxRelay` claim rows with `SKIP LOCKED` and run two relays concurrently. Assert there are no duplicates.
2. Add a timeout: sagas in `DEBITED` for more than 30 s get compensated by a scheduled job.
3. Add a third choreography participant (a fraud check) that can emit `TransferRejected`.
4. Implement outbox retention that deletes in batches of 1000, and a test for it.
