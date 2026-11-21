# 21 System Design: Interview Guide

> Ten fintech system designs in RESHADED format (Requirements, Estimation, Storage, High-level, APIs, Detailed, Evaluation, Distinctive component), with SVG diagrams, a tested capacity estimator, and the reflexes interviewers expect in money systems.
> Code: `com.fintech.systemdesign` · Run: `mvn -q test -pl 21-system-design` · Regenerate: `python3 21-system-design/generate_designs.py 21-system-design`

---

## 1. The 60-second pitch

A fintech design interview rewards **correctness under failure** more than raw scale. Use a fixed structure (RESHADED) so nothing is forgotten. Do the estimates with Little's law, and keep these reflexes:

- **Idempotency** on every mutating call.
- **Double-entry** for every money movement.
- **Unknown outcomes** (timeouts) resolved by inquiry and reconciliation, never by guessing.
- **CP on the money path,** and eventual consistency for read models.
- **Reconciliation and control totals** as part of the design, not an afterthought.

The 10 designs in `designs/` are worked examples. `DesignDocsTest` keeps their numbers honest.

---

## 2. RESHADED in a 45-minute interview

| Minutes | Step | What to produce | Common miss |
|---|---|---|---|
| 0–5 | **R**equirements | Functional list, NFRs (availability, latency p99, consistency, durability, compliance), explicit non-goals | Forgetting compliance (PCI, PSD2, data residency) and audit |
| 5–10 | **E**stimation | Average and peak TPS, storage over retention, bandwidth, in-flight concurrency | Not using peak, and forgetting replication factor |
| 10–15 | **S**torage + **A**PIs | Core tables and keys, idempotency keys, 3–5 endpoints with status codes | No idempotency key, money as a float |
| 15–25 | **H**igh-level | Boxes and arrows, sync vs async, system of record | Two systems of record for balances |
| 25–38 | **D**etailed | The 2–3 hard parts: concurrency, failure modes, idempotency, reconciliation | Hand-waving "use Kafka" without delivery semantics |
| 38–45 | **E**valuation + **D**istinctive | Trade-offs, bottlenecks, what breaks first, next steps | No trade-offs stated |

---

## 3. Estimation toolkit (`CapacityEstimator`)

```java
Estimate e = CapacityEstimator.estimate(new Spec(dailyEvents, peakFactor, recordBytes, retentionYears, replication));
// avgTps = daily / 86,400 ; peakTps = avg × peakFactor
// storage = daily × bytes × 365 × years × replication     (exact BigDecimal, HALF_UP to 0.1 TB)
CapacityEstimator.concurrency(tps, latencySeconds)          // Little's law: L = λ × W
CapacityEstimator.seriesAvailability(0.999, 0.999)          // = 0.998   (all must work)
CapacityEstimator.parallelAvailability(0.99, 2)             // = 0.9999  (any one works)
```

**Numbers to know:**

| Fact | Value |
|---|---|
| Seconds per day | 86,400 (≈ 10⁵) |
| 1M events per day | ≈ 12 TPS average |
| 100M events per day | ≈ 1,157 TPS average |
| Typical peak factor | 2–5× |
| 99.9% availability | 43.8 min downtime per month (8.76 h per year) |
| 99.99% availability | 4.38 min per month |
| Little's law example | 2,000 TPS × 0.2 s = 400 requests in flight |

Pools, threads and connections must cover the in-flight count, and the DB must cover the sum across all pods.

Tests: `classicNumbers`, `littlesLawSizesPools`, `availabilityInSeriesAndParallel`. `DesignDocsTest.estimatesMatchTheCapacityFormula` fails if any design document's numbers drift from the formula. The Python generator uses exact decimals because of a `229.95` rounding mismatch found earlier.

---

## 4. The ten designs at a glance

| # | Design | Hard part (Distinctive component) | Key patterns |
|---|---|---|---|
| 01 | Payment processing gateway | **Unknown-outcome handling**: a PSP timeout leads to a status inquiry, then reconciliation. Never retry blindly. | Idempotency keys, PSP routing and breakers (12), outbox (10) |
| 02 | Digital wallet and P2P | **Suspense-account saga** for cross-shard transfers | Sharding by user (08), saga (10), double-entry (07) |
| 03 | Real-time fraud detection | **Point-in-time correct features**: training and serving see the same feature values as of the event time | Streaming aggregates, feature store, rules plus model, latency budget |
| 04 | Double-entry ledger | **Sub-account striping** for hot accounts | Append-only postings, balances, reconciliation (05/07) |
| 05 | Merchant settlement and payouts | **Control totals at every hop** | Batch files (19 p19), netting (19 p11), ShedLock (11) |
| 06 | FX rate and quote service | **Fail closed on stale prices** | Quote with TTL and rate lock, caching (08), bid/ask (19 p02) |
| 07 | Account-level concurrency control | **Decision ladder:** partition, then a database lock, then a fenced distributed lock | Single-writer partitions (09), row locks (06), fencing (11) |
| 08 | Reconciliation platform | **Aggregate (N:1) matching with business-key bucketing**: turns subset-sum into a hash join | Matching passes (19 p09), case management |
| 09 | Card authorisation | **Two-phase money:** a hold, then clearing, where the amounts legitimately differ, plus stand-in processing | Holds, ISO 8583, timeouts, reversals |
| 10 | Webhook delivery | **Per-endpoint isolation:** keyed queues, concurrency caps and breakers | Retries with backoff (19 p14), HMAC signing (19 p03), DLQ |

Each design has `designs/NN-*.md` (full RESHADED write-up) and `diagrams/NN-*.svg`. `DesignDocsTest` verifies ten documents in RESHADED order, valid SVGs that are referenced from the docs and accessible (`<title>`), and correct estimates.

---

## 5. Fintech reflexes (say these unprompted)

1. **Money representation:** integer minor units or `NUMERIC`, a currency on every amount, explicit rounding rules.
2. **Idempotency** keys on every mutating API, stored with the result.
3. **Double-entry ledger** as the system of record. Balances are derived or cached and reconciled.
4. **Unknown outcomes:** a timeout is neither a success nor a failure. Resolve it by status inquiry, and by reconciliation as the backstop.
5. **Consistency:** CP for balances and postings, eventual consistency for history views, analytics and notifications.
6. **Exactly-once effects** through outbox, inbox and idempotent consumers.
7. **Audit and compliance:** immutable audit trails, PCI scope reduction through tokenisation, data residency, retention, and four-eyes approval for manual adjustments.
8. **Reconciliation** with every external party, every day. Control totals on files.
9. **Observability:** SLOs on business outcomes (authorisation success rate), not just HTTP.
10. **Failure drills:** a PSP down, a region down, a duplicate file, a clock skew.

---

## 6. Interview Q&A

### Fundamentals

**Q1. Walk me through estimating a payments system with 50M transactions per day.**
- Average: 50M / 86,400 ≈ 579 TPS. With a 5× peak factor, about 2,900 TPS.
- At 2 KB per transaction across all tables, with 3× replication and 7 years of retention: 50M × 2 KB × 365 × 7 × 3 ≈ 767 TB.
- In-flight requests at 200 ms latency and peak load: about 580.

So shard by merchant or account, keep hot data in a fast store, and archive cold data.

**Q2. What does "unknown outcome" mean, and how do you design for it?**
A call times out after the request may have reached the PSP or bank. You don't know whether the money moved. To design for it:
- Persist the attempt *before* calling, with an idempotency key.
- On timeout, mark it `UNKNOWN`. Query the status with the same key (an inquiry API), and retry only if the inquiry confirms it was not processed.
- Reconcile with settlement files as the final authority.

**Q3. Why put the double-entry ledger at the centre?**
It is the single source of truth for money. Every movement balances, history is immutable, any balance can be explained, and it maps directly onto accounting and regulatory reporting. Other services (wallets, cards, payouts) post to it.

**Q4. Where would you use eventual consistency in a bank?**
Transaction history views, search, analytics, notifications, recommendation and fraud features (with care), and statements. Never for the balance check that authorises a debit.

### Intermediate

**Q5. How do you handle a hot account, such as a large merchant's settlement account?**
- Sub-account striping: N sub-accounts, credits spread across them, the balance is their sum, and debits go through a sweeper.
- Or batch postings: aggregate many small credits into one posting per second.
- Or a single-writer partition (one Kafka partition per account).

The overdraft check applies only to debits, so credits can be commutative.

**Q6. Design idempotency across a multi-step flow: API → PSP → ledger.**
- **API layer:** the client key, scoped to the client, stored with the request hash and the response.
- **PSP call:** a deterministic key derived from the client key and the step.
- **Ledger posting:** a unique business reference.
- **Events:** an event id, de-duplicated by inboxes.

Every hop can then be retried independently without duplicating anything.

**Q7. How do you make a card authorisation flow fast and safe?**
- Keep the latency budget (around 100–300 ms end to end) by putting fraud features, limits and balance in low-latency stores.
- Place a hold instead of moving money. Clearing comes later, with a possibly different amount (tips, FX).
- Use stand-in processing when the core is down: approve under a threshold using cached limits, and reconcile later.
- Process reversals for timeouts.
- Treat ISO 8583 idempotency (STAN, RRN) carefully.

**Q8. How do you design webhook delivery so one slow customer doesn't hurt the others?**
- Per-endpoint queues, or keyed partitions.
- A concurrency cap and a circuit breaker per endpoint.
- Exponential backoff with jitter, then a DLQ after N attempts.
- HMAC-signed payloads with timestamps, and at-least-once semantics with an event id for consumers to de-duplicate.
- A replay API, and endpoint health dashboards.

### Senior

**Q9. Multi-region active-active for payments: what changes?**
- Money correctness wants a single writer per account. Partition accounts by home region (active-active across *accounts*, active-passive per account).
- Cross-region transfers become sagas.
- Global idempotency keys must route to the owning region.
- Replicate asynchronously for DR, with a known RPO, or synchronously within a metro area for RPO=0, at a latency cost.
- Failover needs fencing, so the old region cannot keep writing.
- Reconciliation runs across regions after failover.

**Q10. How do you migrate a ledger to a new data store with zero downtime?**
1. Dual-write through the outbox, or CDC from the old store to the new one.
2. Backfill history, and reconcile continuously, old vs new, by account balance and posting counts.
3. Shadow-read and compare.
4. Switch reads per account cohort, then switch writes per cohort with a short freeze per account.
5. Keep the old store read-only for the rollback window.

That is the strangler pattern applied to data (module 13).

**Q11. How do you decide between a distributed lock and partitioning?**
Use the decision ladder from design 07:
1. **Partition first.** A single writer per key (Kafka partition, actor, shard) removes contention by construction.
2. **Then database row locks or optimistic versions** within one database.
3. **Fenced distributed locks** only when the resource spans systems.

Locks without fencing are efficiency hints, not safety (module 11).

**Q12. What fails first in your payment gateway at 10× traffic?**
Usually, in order:
1. The DB connection budget (pods × pool).
2. Hot partitions or hot accounts.
3. PSP rate limits.
4. Synchronous fraud scoring latency.
5. Outbox relay throughput.

Mitigations: connection pooling with PgBouncer, sharding, multi-PSP routing, async fraud for low-risk flows, CDC instead of polling, and load shedding of low-priority traffic.

### Scenario

**Q13. The settlement file sent to the bank was processed twice.**
Detect it with control totals and the bank's duplicate-file check, or on your side through the unique file reference and hash. To recover:
1. Raise an incident.
2. Contact the bank for a recall.
3. Post reversing ledger entries when the recall confirms.

Prevent it with:
- An idempotent file reference.
- A state machine on the batch with CAS transitions.
- ShedLock or leader election plus fencing on the submit job (module 11).

**Q14. The fraud model is down. Approve or decline?**
It is a policy decision, made in advance and encoded in configuration:
- Fall back to rules only.
- Approve low-risk and low-value transactions (stand-in thresholds) and decline or hold high-risk ones.
- Log every fallback decision for later review.

Never fail open silently for everything.

**Q15. An interviewer asks you to "use blockchain" for the ledger.**
Ask why. In a single organisation, a permissioned database with append-only postings, hash-chained audit (module 07) and external anchoring gives tamper evidence without consensus overhead. Distributed ledgers fit multi-party settlement without a trusted operator, which is rarely the requirement.

---

## 7. How to practise

1. Pick a design, close the doc, and do a 45-minute RESHADED run aloud with a timer.
2. Compare it with `designs/NN-*.md`. Did you find the Distinctive component?
3. Do the estimates with `CapacityEstimator` and check them against the doc.
4. Redraw the SVG from memory.
5. Answer: what breaks first at 10×, and what is your unknown-outcome story?
