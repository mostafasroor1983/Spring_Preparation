# 08. Reconciliation platform

<!-- capacity: daily=60000000 peakFactor=3 recordBytes=500 years=7 replication=3 latency=2.0 -->

![Reconciliation platform](../diagrams/08-reconciliation.svg)

Structured with **RESHADED**: Requirements, Estimation, Storage, High-level design, APIs, Detailed design, Evaluation, Distinctive component.

## R - Requirements

- Continuously reconcile internal records (ledger, payments) with external sources (PSP reports, bank statements, card network files).
- Match 1:1, 1:N and N:1 with tolerances; classify breaks; route exceptions to operations with SLAs.
- NFR: 99.9 % auto-match, daily close by 08:00, every break traceable, rules versioned and auditable.

## E - Estimation

| Metric | Value | How |
|---|---|---|
| Daily events | 60,000,000 | given |
| Average TPS | 694 | daily / 86,400 |
| Peak TPS | 2,084 | average x 3 (peak factor) |
| Record size | 500 bytes | row + indexes + event copy |
| Peak write bandwidth | 1.0 MB/s | peak TPS x record size |
| Storage | 230.0 TB | daily x size x 365 x 7 years x 3 replicas |
| In-flight requests at peak | 4,168 | Little's law: peak TPS x 2 s latency |

## S - Storage schema

- `recon_records(source, external_id, amount, currency, value_date, reference, raw, ingested_at)` normalised
- `matches(id, rule_version, left_ids[], right_ids[], status, matched_at)`
- `breaks(id, type, age, owner, sla_due, resolution, journal_id)`
- Raw files archived immutable (S3 Object Lock) with checksums

## H - High-level design

Connectors fetch files/APIs (SFTP, camt.053, PSP settlement reports), parse and normalise into a common record format with idempotent ingestion. A matching engine runs rule cascades (exact reference -> amount+date window -> aggregate matching), partitioned by currency and date. Unmatched items become breaks in a case tool; resolutions produce adjusting journals.

## A - APIs

- `POST /v1/sources/{id}/files` (upload/ingest, idempotent by file hash)
- `GET /v1/breaks?status=open&age>2d` ; `POST /v1/breaks/{id}/resolve` {reason, journal}
- `PUT /v1/rules` (versioned, dry-run against yesterday before activation)

## D - Detailed design

- **Cascade** (module 19 P09): exact ref+amount; ref with amount difference = break type FEE/FX; amount+date tolerance; aggregation (one bank credit = sum of 500 card payouts for that day/merchant).
- **Aggregation matching**: group candidates by (counterparty, value date, currency) and match sums; subset-sum is NP-hard, so restrict search with business keys.
- **Idempotent ingestion**: file hash + line number as natural key; re-delivered files are no-ops.
- **Ageing & SLAs**: breaks escalate by age and amount; aged breaks trigger provisions in finance.
- **Rule changes** are tested in dry-run mode against a historical day and diffed before going live.

## E - Evaluation

- Batch + streaming: intraday matching on arriving data, end-of-day full pass for completeness.
- Scalability: partition by currency/date/counterparty; hash joins in a distributed engine (Spark/Flink) for very large days.
- Controls: four-eyes on manual matches, immutable raw files, full lineage from break to journal.
- Metrics: auto-match rate, break count/value by age, time to resolve.

## D - Distinctive component

**Aggregate (N:1) matching with business-key bucketing**: turns an NP-hard subset-sum into a tractable hash join, which is where most real-world unmatched volume hides.
