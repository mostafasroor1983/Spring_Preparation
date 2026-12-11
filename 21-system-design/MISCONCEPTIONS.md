# 21 System Design: Misconceptions and Advanced Topics

> The design-interview assumptions that sink fintech answers (estimation, availability, consistency, timeouts, ledgers, scaling), why they fail, the simple correct framing, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md) · [designs/](designs/)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "Average TPS is what I size for."

**Why it fails.** Traffic peaks at 2–5× the average (paydays, Black Friday, end of month), and storage multiplies by replication and retention. Sizing from the average gives a system that falls over at the first peak.

```text
50M tx/day → 579 TPS average → ×5 peak = 2,894 TPS
2 KB × 50M × 365 × 7 years × 3 replicas ≈ 767 TB          (not "100 GB a year")
in flight (Little's law) = 2,894 TPS × 0.2 s ≈ 580 concurrent requests
```

**Rule.** Size for the peak, multiply storage by retention and replication, and derive pools and threads from Little's law.

**Proven by:** `CapacityEstimatorTest.classicNumbers`, `CapacityEstimatorTest.littlesLawSizesPools`, `DesignDocsTest.estimatesMatchTheCapacityFormula`

### M2. "Each component is 99.9% available, so the system is 99.9% available."

**Why it fails.** Components *in series* multiply: gateway 99.9% × service 99.9% × database 99.9% ≈ **99.7%**, about three times the downtime you promised. Redundancy works the other way: two independent 99% replicas give 1 − 0.01² = 99.99%.

**Rule.** Compute availability through the real call path. Add redundancy where the series product falls short, and cut synchronous dependencies from the critical path.

**Proven by:** `CapacityEstimatorTest.availabilityInSeriesAndParallel`

### M3. "A timeout from the PSP means the payment failed: retry it or mark it failed."

**Why it fails.** A timeout is **unknown**: the PSP may have charged the card. Retrying without idempotency double-charges, and marking it failed refunds a customer who paid.

```text
Right: persist the attempt BEFORE calling (idempotency key) → on timeout mark UNKNOWN
       → status inquiry with the same key → retry only if "not found" → settlement files reconcile the rest
```

**Rule.** Every design with an external money call has an explicit unknown-outcome path. It is the distinctive component of the payments-gateway design.

**Proven by:** `DesignDocsTest.paymentsGatewayDesignHandlesUnknownOutcomes`

### M4. "Use eventual consistency everywhere; it scales."

**Why it fails.** Authorising a debit against an eventually consistent balance lets two concurrent debits both pass: an overdraft by design. Some reads must be strongly consistent.

**Rule.** Money paths (balance checks, postings) are **CP**: one writer per account, a strongly consistent store. Read models, history, search and notifications are eventual.

### M5. "A distributed lock solves account-level concurrency at scale."

**Why it fails.** Locks with TTLs need fencing for correctness (module 11), add a network hop to every operation, and the lock service becomes the bottleneck. Often the problem disappears with the right partitioning.

**Rule.** Follow the decision ladder (design 07):
1. **Partition** so each account has a single writer (a Kafka partition, a shard).
2. **Lock inside one database** (row locks or `@Version`).
3. **Use a fenced distributed lock** only for resources that span systems.

**Proven by:** `DesignDocsTest.ledgerAndLockingDesignsStripeHotAccountsAndFenceLocks`

### M6. "Reconciliation is a nightly report; the design doesn't need it."

**Why it fails.** Every hop that moves money can drop, duplicate or alter it: PSP, bank file, ledger. Without control totals and continuous reconciliation, errors are found by customers or auditors weeks later.

**Rule.** Design control totals at every hop, and continuous matching with case management. Breaks become incidents, and nothing auto-corrects money (designs 05 and 08).

---

## Advanced topics made clear

### A1. RESHADED as a time budget

| Minutes | Step | Leave with |
|---|---|---|
| 0–5 | Requirements | Functional list, NFRs, non-goals, compliance |
| 5–10 | Estimation | Peak TPS, storage, in-flight concurrency |
| 10–15 | Storage and APIs | Keys, idempotency keys, 3–5 endpoints |
| 15–25 | High-level design | Boxes, the system of record, sync vs async |
| 25–38 | Detailed design | The 2–3 hard parts: concurrency, failure, idempotency |
| 38–45 | Evaluation and distinctive component | Trade-offs, what breaks first, what's next |

**Proven by:** `DesignDocsTest.followsReshadedInOrder`, `DesignDocsTest.thereAreTenDesignsAndTenDiagrams`

### A2. Hot accounts, three answers

A merchant settlement account receiving 5,000 credits a second cannot take a row lock per credit:
1. **Sub-account striping:** credit one of N rows; the balance is their sum.
2. **Batch postings:** aggregate credits per second into one posting.
3. **Single-writer partition:** one consumer owns the account and applies credits in order.

Credits need no overdraft check, so they can be commutative. Debits stay strongly checked.

**Proven by:** `DesignDocsTest.ledgerAndLockingDesignsStripeHotAccountsAndFenceLocks`

### A3. Two-phase money in card authorisation

Authorisation places a **hold**; clearing later moves money, possibly for a different amount (tips, FX, partial shipment). Model holds explicitly, expire them, and reconcile clearing against holds. Stand-in processing approves small amounts from cached limits when the core is down, and reconciles afterwards.

**Proven by:** `DesignDocsTest.cardAuthorizationDesignModelsHoldsAndStandIn`

---

## Takeaway

1. Size for the peak, with replication and retention, and use Little's law for pools.
2. Availability multiplies along the call path.
3. A timeout is an unknown outcome: inquire, then reconcile.
4. Money paths are strongly consistent. Everything else can be eventual.
5. Partition before you lock, and design reconciliation in from the start.
