# 04. Double-entry ledger service

<!-- capacity: daily=200000000 peakFactor=3 recordBytes=400 years=10 replication=3 latency=0.02 -->

![Double-entry ledger service](../diagrams/04-ledger.svg)

Structured with **RESHADED**: Requirements, Estimation, Storage, High-level design, APIs, Detailed design, Evaluation, Distinctive component.

## R - Requirements

- Single source of truth for balances across products: every movement is a balanced journal of postings.
- Immutable history, reversals instead of updates, point-in-time balances, idempotent posting API.
- NFR: 10k postings/s sustained, read balance p99 < 20 ms, zero tolerance for imbalance; 10-year retention.

## E - Estimation

| Metric | Value | How |
|---|---|---|
| Daily events | 200,000,000 | given |
| Average TPS | 2,315 | daily / 86,400 |
| Peak TPS | 6,945 | average x 3 (peak factor) |
| Record size | 400 bytes | row + indexes + event copy |
| Peak write bandwidth | 2.8 MB/s | peak TPS x record size |
| Storage | 876.0 TB | daily x size x 365 x 10 years x 3 replicas |
| In-flight requests at peak | 139 | Little's law: peak TPS x 0.02 s latency |

## S - Storage schema

- `accounts(id, type, currency, normal_side, balance, version)`
- `journals(id, idempotency_key UNIQUE, effective_at, recorded_at, description)`
- `postings(journal_id, account_id, direction, amount)` partitioned by month, append-only (no UPDATE/DELETE grants)
- `balance_snapshots(account_id, as_of, balance)` daily for fast historical queries

## H - High-level design

Ledger API validates and posts journals inside one DB transaction (lock touched accounts in id order, check balanced, write postings, update cached balances). An outbox publishes `journal.posted`. Read replicas and a balance cache serve queries. Nightly reconciliation proves cached balances = sum of postings and trial balance = 0.

## A - APIs

- `POST /v1/journals` {idempotency_key, effective_at, postings[{account, direction, amount}]}
- `GET /v1/accounts/{id}/balance?as_of=` ; `GET /v1/accounts/{id}/postings?cursor=`
- `POST /v1/journals/{id}/reverse`

## D - Detailed design

- **Invariant enforcement**: sum(debits) = sum(credits) per journal checked in code AND by a deferred constraint trigger; overdraft checks for liability accounts under row lock.
- **Hot accounts** (fees revenue, settlement): writes to N sub-accounts chosen by hash of journal id; balance = sum of sub-accounts; or async batch posting for non-customer accounts.
- **Bitemporal**: effective_at (business time) vs recorded_at (system time) so backdated corrections never change issued statements (module 19 P13).
- **Throughput**: batch multiple journals per transaction from a queue for internal flows; keep transactions short; partitioned postings table for vacuum/archival.
- **Tamper evidence**: hash-chain journals per day; anchor daily root hash externally.

## E - Evaluation

- Correctness over availability: if the DB is unavailable, posting stops (CP); upstream services queue via outbox.
- Scale-out: shard by account owner when one cluster saturates; cross-shard journals via suspense accounts (design 02).
- Reads isolated on replicas with lag monitoring; balance reads that gate money movement go to the primary.
- Auditability: every number explainable by postings.

## D - Distinctive component

**Sub-account striping for hot accounts**: removes row-lock contention on a few platform accounts that touch every transaction, without giving up double-entry.
