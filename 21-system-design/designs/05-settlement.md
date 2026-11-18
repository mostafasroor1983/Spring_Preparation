# 05. Merchant settlement and payouts

<!-- capacity: daily=30000000 peakFactor=2 recordBytes=600 years=7 replication=3 latency=1.0 -->

![Merchant settlement and payouts](../diagrams/05-settlement.svg)

Structured with **RESHADED**: Requirements, Estimation, Storage, High-level design, APIs, Detailed design, Evaluation, Distinctive component.

## R - Requirements

- Daily, compute what each of 2 M merchants is owed: captured payments - refunds - chargebacks - fees, per currency.
- Net positions, pay out by bank transfer before the cut-off, reconcile against acquirer settlement files.
- NFR: batch completes in < 2 h, exactly-once payouts, reproducible statements, holds/reserves for risky merchants.

## E - Estimation

| Metric | Value | How |
|---|---|---|
| Daily events | 30,000,000 | given |
| Average TPS | 347 | daily / 86,400 |
| Peak TPS | 695 | average x 2 (peak factor) |
| Record size | 600 bytes | row + indexes + event copy |
| Peak write bandwidth | 0.4 MB/s | peak TPS x record size |
| Storage | 138.0 TB | daily x size x 365 x 7 years x 3 replicas |
| In-flight requests at peak | 695 | Little's law: peak TPS x 1 s latency |

## S - Storage schema

- `settlement_items(merchant_id, settlement_date, type, amount, currency, source_id UNIQUE)`
- `settlement_batches(id, date, status, totals, checksum)`
- `payouts(id, merchant_id, batch_id, amount, currency, bank_ref, status, idempotency_key UNIQUE)`
- `reserves(merchant_id, percent, release_after_days)`

## H - High-level design

Events from payments/refunds/disputes flow into settlement items (idempotent on source id). At cut-off, a partitioned batch job aggregates per merchant and currency, applies fees and reserves, writes the batch with control totals, generates payout instructions (ISO 20022 pain.001 files or API) and posts the ledger journals. Incoming acquirer files are reconciled against expected amounts.

## A - APIs

- `GET /v1/merchants/{id}/settlements?date=` (statement with line items)
- `POST /v1/settlement-batches/{date}/run` (idempotent; re-running yields the same batch)
- Bank file exchange via SFTP / host-to-host with checksums and acknowledgements

## D - Detailed design

- **Cut-off semantics**: item belongs to the batch of its captured_at in the merchant's settlement timezone; late events roll to the next batch, never mutate a closed one.
- **Exactly-once payouts**: payout idempotency key = merchant + batch; bank file includes the key as end-to-end id; bank rejections create reversal journals and requeue.
- **Partitioning**: batch split by merchant id range across workers (SKIP LOCKED work queue, module 06); each partition idempotent so failures restart only that slice.
- **Control totals**: count and sum per currency at every stage (items -> batch -> file -> bank ack) to catch silent loss.
- **Negative balances** (refunds > sales): carry forward or debit the merchant's bank account per contract.

## E - Evaluation

- Throughput: 30 M items/day aggregated in SQL (GROUP BY merchant, currency) per partition: minutes, not hours.
- Correctness: double-entry journals for every payout; daily three-way reconciliation (our ledger, acquirer file, bank statement).
- Operational risk: batch re-runs are safe; manual adjustments are journals with approvals.
- Liquidity: netting reduces transfers; payout timing aligned with acquirer funding.

## D - Distinctive component

**Control totals at every hop**: count+sum checkpoints turn 'did we pay everyone exactly once?' into a mechanical assertion instead of an investigation.
