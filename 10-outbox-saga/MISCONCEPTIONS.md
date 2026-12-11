# 10 Outbox, Inbox and Sagas: Misconceptions and Advanced Topics

> Dual writes, event publication, de-duplication and long-running business transactions: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "Save, then publish: if the publish fails I'll just retry."

**Why it fails.** Two systems, no shared transaction, and the crash can come *between* them:

| Order | Crash point | Result |
|---|---|---|
| save, then publish | Process dies after the DB commit | Transfer exists, event lost forever |
| publish, then save | DB commit fails | Event announces a transfer that doesn't exist |

```java
@Transactional void transfer() { repo.save(t); kafka.send(evt); }          // Wrong: dual write

@Transactional void transfer() {                                          // Right: one DB transaction
  repo.save(t);
  outbox.insert(evt);              // same commit → both or neither
}                                  // a relay (or CDC) publishes outbox rows afterwards
```

**Rule.** Never write to two systems in one code path. Write the event *as data* in the same transaction.

**Proven by:** `OutboxInboxTest.outboxRowIsWrittenAtomicallyWithTheBusinessChange`

### M2. "`@TransactionalEventListener(AFTER_COMMIT)` is an outbox."

**Why it fails.** The listener runs **after** the commit, in memory. If the process dies between the commit and the send, the event is gone: nothing durable records that it was owed.

**Rule.** "After commit" is fine for best-effort work such as cache eviction or UI notifications. For events other systems rely on, the intent must be a **row** committed with the change.

**Proven by:** `OutboxInboxTest.relayPublishesInSequenceOrderAndMarksRows`

### M3. "The outbox relay publishes each event exactly once."

**Why it fails.** The relay does publish, then mark the row published. A crash between those two steps republishes the row on restart. The relay is **at-least-once** by construction, and broker redeliveries add more duplicates.

```java
// Right: every consumer de-duplicates in the same transaction as its effect (an inbox)
BEGIN; INSERT INTO inbox(message_id, consumer) ...  -- duplicate → skip;  apply effect; COMMIT;
```

**Rule.** Outbox producers are at-least-once, so inbox consumers must be idempotent.

**Proven by:** `OutboxInboxTest.failureInjection_relayCrashAfterPublishCausesRedeliveryWhichTheInboxDeduplicates`, `OutboxInboxTest.failureInjection_brokerRedeliveryIsAlsoDeduplicated`

### M4. "Running two relay instances doubles throughput."

**Why it fails.** Both read the same unpublished rows: you get duplicates, and per-aggregate **order breaks** because the instances interleave.

**Rule.** Run a single active relay (leader election or ShedLock, module 11), or claim disjoint batches with `FOR UPDATE SKIP LOCKED` (module 06) while keeping per-aggregate order through the message key. CDC (Debezium) avoids the problem by tailing the log.

**Proven by:** `OutboxInboxTest.cdcEnvelopeFromDebeziumIsRoutedLikeTheRelayWould`

### M5. "A saga is just a chain of HTTP calls with try/catch."

**Why it fails.** If the orchestrator crashes mid-chain, the knowledge of "debit done, credit not done, compensation owed" is lost with the process memory. Money stays debited.

```java
try { debit(); credit(); } catch (Exception e) { refund(); }   // Wrong: a crash loses the state

saga_instances(id, state, current_step, payload)                // Right: persist BEFORE each step,
resume(): continue (or compensate) from current_step after a restart
```

**Rule.** Persist saga state durably, make each step and compensation idempotent, and resume on start-up.

**Proven by:** `SagaTest.failureInjection_orchestratorCrashIsResumedFromPersistedState`, `SagaTest.orchestrationCompensatesWhenAStepFails`

### M6. "Compensation is a rollback."

**Why it fails.** The step already **committed**, and others may have seen it (a balance, a notification). A compensation is a new forward business action (a refund, a reversal journal) with its own side effects. Some steps cannot be compensated at all, such as an email that was sent or a SWIFT transfer that has gone.

**Rule.**
- Order the steps: compensable steps first, the irreversible **pivot** step next, and only retriable steps after it.
- Validate early, so you never credit before you know the debit can succeed.

**Proven by:** `SagaTest.orchestrationRejectsInsufficientFundsBeforeAnyCredit`, `SagaTest.failureInjection_choreographyCompensatesThroughEvents`

---

## Advanced topics made clear

### A1. The full reliable-messaging pipeline

```
[service DB tx]  business row + outbox row ──commit──▶  relay / CDC ──▶ broker (at-least-once)
                                                                          │
[consumer DB tx] inbox(message_id) + effect ──commit──▶ ack offset   ◀────┘   (duplicate → skip)
```

Each arrow can fail and be retried, because every write is atomic with its bookkeeping. That is "exactly-once *effect*" without distributed transactions.

### A2. Orchestration or choreography

| Question | Orchestration | Choreography |
|---|---|---|
| Who knows the whole flow? | One coordinator with persisted state | Nobody. It emerges from subscriptions. |
| Where do you see a stuck transfer? | The saga table | You must build a projection of events |
| Adding a step | Change the coordinator | Add a subscriber |
| Best for | Money movement with compensations and SLAs | Loosely coupled side effects |

**Proven by:** `SagaTest.orchestrationHappyPath`, `SagaTest.choreographyHappyPathEmitsTheExpectedEventChain`

### A3. Semantic locks replace database locks across steps

You cannot hold a row lock across services or minutes. Mark the business state instead (`status = PENDING`, `reserved_amount`). Other operations respect the mark, and the saga clears it on completion or compensation.

---

## Takeaway

1. One code path writes to one system. Events travel as outbox rows.
2. After-commit listeners are not durable.
3. Producers are at-least-once, so consumers deduplicate in the same transaction as the effect.
4. Sagas persist their state, compensate forward, and put irreversible steps last.
