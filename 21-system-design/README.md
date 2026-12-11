# 21 System design: ten RESHADED fintech designs

**Run:** `mvn -q test -pl 21-system-design` (validates every document and diagram, and recomputes every estimate)

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

**Edit:** change the content in `generate_designs.py`, then `python3 21-system-design/generate_designs.py 21-system-design` regenerates `designs/`, `diagrams/` and this README.

Each design follows **RESHADED** (Requirements, Estimation, Storage schema, High-level design, APIs, Detailed design, Evaluation, Distinctive component) and has an SVG architecture diagram in `diagrams/`. Estimates come from `CapacityEstimator`, and `DesignDocsTest` fails if a document's numbers drift from the formula.

| # | Design | Peak TPS | Storage | Distinctive component |
|---|---|---|---|---|
| 01 | [Payment processing gateway](designs/01-payments-gateway.md) | 2,894 | 574.9 TB | The unknown-outcome handling |
| 02 | [Digital wallet and P2P transfers](designs/02-digital-wallet.md) | 1,389 | 175.2 TB | The suspense-account saga for cross-shard P2P |
| 03 | [Real-time fraud detection](designs/03-fraud-detection.md) | 3,704 | 350.4 TB | Point-in-time correct features |
| 04 | [Double-entry ledger service](designs/04-ledger.md) | 6,945 | 876.0 TB | Sub-account striping for hot accounts |
| 05 | [Merchant settlement and payouts](designs/05-settlement.md) | 695 | 138.0 TB | Control totals at every hop |
| 06 | [FX rate and quote service](designs/06-fx-pricing.md) | 926 | 16.4 TB | Fail closed on stale prices |
| 07 | [Account-level concurrency control (locking at scale)](designs/07-distributed-locking.md) | 5,788 | 21.9 TB | The decision ladder partition > database lock > fenced distributed lock |
| 08 | [Reconciliation platform](designs/08-reconciliation.md) | 2,084 | 230.0 TB | Aggregate (N:1) matching with business-key bucketing |
| 09 | [Card issuing: authorisation processing](designs/09-card-authorization.md) | 2,778 | 367.9 TB | Two-phase money (hold then clear) with amounts that legitimately differ between phases, plus stand-in processing |
| 10 | [Webhook delivery platform](designs/10-webhook-delivery.md) | 6,945 | 328.5 TB | Per-endpoint isolation (keyed queues + concurrency caps + breakers) |

## How to run a 45-minute design interview with RESHADED

| Minutes | Step | Output |
|---|---|---|
| 0-5 | Requirements | functional list, NFRs (availability, latency, consistency, compliance), explicit non-goals |
| 5-10 | Estimation | TPS (avg/peak), storage, bandwidth, in-flight requests (Little's law) |
| 10-15 | Storage + APIs | core tables/keys, idempotency keys, the 3-5 endpoints |
| 15-25 | High-level design | boxes and arrows, sync vs async, system of record |
| 25-38 | Detailed design | the 2-3 hard parts: concurrency, failure modes, idempotency, reconciliation |
| 38-45 | Evaluation | trade-offs, bottlenecks, what breaks first, what you would build next |

## Fintech-specific reflexes

- Money: integer minor units or `NUMERIC`/`BigDecimal`, explicit rounding, currency on every amount.
- Every mutating API is idempotent; every money movement is double-entry; every change is audited.
- Timeouts produce **unknown** outcomes: resolve by inquiry and reconciliation, never by guessing.
- Prefer consistency (CP) on the money path and eventual consistency for read models and notifications.
- Reconciliation and control totals are part of the design, not an afterthought.
- Compliance shapes architecture: PCI scope reduction (tokenisation), data residency, retention, four-eyes.
