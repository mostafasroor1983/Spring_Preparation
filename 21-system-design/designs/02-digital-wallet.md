# 02. Digital wallet and P2P transfers

<!-- capacity: daily=20000000 peakFactor=6 recordBytes=800 years=10 replication=3 latency=0.15 -->

![Digital wallet and P2P transfers](../diagrams/02-digital-wallet.svg)

Structured with **RESHADED**: Requirements, Estimation, Storage, High-level design, APIs, Detailed design, Evaluation, Distinctive component.

## R - Requirements

- Users hold balances in several currencies, top up by card/bank, send P2P transfers, withdraw to bank.
- Balances never negative; every movement double-entry; regulatory limits (KYC tiers) per user.
- NFR: P2P transfer p99 < 300 ms, 99.95 % availability, no lost or duplicated money ever, full audit trail for 10 years.

## E - Estimation

| Metric | Value | How |
|---|---|---|
| Daily events | 20,000,000 | given |
| Average TPS | 231 | daily / 86,400 |
| Peak TPS | 1,389 | average x 6 (peak factor) |
| Record size | 800 bytes | row + indexes + event copy |
| Peak write bandwidth | 1.1 MB/s | peak TPS x record size |
| Storage | 175.2 TB | daily x size x 365 x 10 years x 3 replicas |
| In-flight requests at peak | 209 | Little's law: peak TPS x 0.15 s latency |

## S - Storage schema

- `wallet_accounts(id, user_id, currency, balance, version)` - cached balance
- `journal_entries(id, idempotency_key UNIQUE, type, created_at)` + `postings(journal_id, account_id, direction, amount)`
- `limits_usage(user_id, period, amount)` for KYC tier enforcement
- Sharded by `user_id` (both legs of a P2P transfer may live on different shards).

## H - High-level design

Mobile app -> API gateway -> Wallet API -> Ledger service (double-entry, module 07). Same-shard transfers are one local transaction; cross-shard transfers run as a saga with a holding (suspense) account. Top-ups/withdrawals go through the payments gateway (design 01).

## A - APIs

- `POST /v1/transfers` {from_wallet, to_user, amount, currency} (Idempotency-Key)
- `GET /v1/wallets/{id}` ; `GET /v1/wallets/{id}/transactions?cursor=`
- `POST /v1/topups` ; `POST /v1/withdrawals` (async, status via push)

## D - Detailed design

- **Same shard**: lock both accounts in id order (`SELECT ... FOR UPDATE`), post the balanced journal, update cached balances, outbox event - one transaction.
- **Cross shard saga**: (1) debit sender into `SUSPENSE` on shard A, (2) credit receiver from `SUSPENSE` on shard B, (3) close. Each step idempotent with the transfer id; compensation re-credits the sender. Suspense balance must be zero at rest: monitored.
- **Hot accounts** (a merchant receiving thousands of P2P payments/s): split into N sub-accounts and sum for reads, or batch credits.
- **Limits**: check-and-increment atomically (`UPDATE limits_usage SET amount = amount + ? WHERE amount + ? <= limit`).
- **Reads**: transaction history from a CQRS read model (Kafka -> Elasticsearch/Cassandra) so the ledger DB only serves writes.

## E - Evaluation

- Consistency: strong per shard; cross-shard transfers eventually consistent (seconds) but never lose money thanks to suspense + reconciliation.
- Availability: shard failure affects only its users; read model can lag without blocking transfers.
- Fraud: velocity rules (design 03) inline before posting.
- Scale: 20 M transfers/day fits one large PostgreSQL; sharding gives headroom and blast-radius isolation.

## D - Distinctive component

The **suspense-account saga** for cross-shard P2P: it keeps double-entry invariants per shard and makes in-flight money visible and reconcilable at any moment.
