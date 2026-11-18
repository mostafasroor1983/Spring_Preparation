# 01. Payment processing gateway

<!-- capacity: daily=50000000 peakFactor=5 recordBytes=1500 years=7 replication=3 latency=0.4 -->

![Payment processing gateway](../diagrams/01-payments-gateway.svg)

Structured with **RESHADED**: Requirements, Estimation, Storage, High-level design, APIs, Detailed design, Evaluation, Distinctive component.

## R - Requirements

- Merchants create payments (card, wallet, bank transfer) via REST; authorise, capture, refund, void.
- Exactly-once money movement from the merchant's point of view: idempotency keys on every mutating call.
- Route to multiple acquirers/PSPs with failover; 3-D Secure redirects; webhooks for async outcomes.
- NFR: 99.99 % availability for authorisation, p99 < 800 ms excluding the PSP, PCI DSS scope minimised, full audit.

## E - Estimation

| Metric | Value | How |
|---|---|---|
| Daily events | 50,000,000 | given |
| Average TPS | 579 | daily / 86,400 |
| Peak TPS | 2,894 | average x 5 (peak factor) |
| Record size | 1,500 bytes | row + indexes + event copy |
| Peak write bandwidth | 4.3 MB/s | peak TPS x record size |
| Storage | 574.9 TB | daily x size x 365 x 7 years x 3 replicas |
| In-flight requests at peak | 1,158 | Little's law: peak TPS x 0.4 s latency |

## S - Storage schema

- `payments(id, merchant_id, idempotency_key UNIQUE(merchant_id,key), amount NUMERIC(19,4), currency, status, psp, psp_ref, version, created_at)`
- `payment_events(payment_id, seq, type, payload, at)` append-only state history
- `idempotency_keys(merchant_id, key, request_hash, response, status, expires_at)`
- `outbox(id, aggregate_id, type, payload, published_at)` for events/webhooks
- Card data never stored here: a PCI-scoped **vault** returns tokens.

## H - High-level design

API gateway (authN, rate limits) -> Payment API (stateless) -> Payment orchestrator (state machine per payment) -> PSP adapters behind a router. PostgreSQL (partitioned by merchant) is the system of record; the outbox feeds Kafka for webhooks, ledger and analytics.

## A - APIs

- `POST /v1/payments` (Idempotency-Key) -> 201 {id, status: requires_action|authorized|declined}
- `POST /v1/payments/{id}/capture` {amount} ; `POST /v1/payments/{id}/refunds` {amount, reason}
- `GET /v1/payments/{id}` ; webhooks `payment.authorized|captured|failed` signed with HMAC

## D - Detailed design

- **State machine** `CREATED -> REQUIRES_ACTION -> AUTHORIZED -> CAPTURED -> (PARTIALLY_)REFUNDED`, transitions guarded by `@Version`; illegal transitions rejected.
- **Idempotency**: reserve key (INSERT) -> call PSP with OUR idempotency key -> persist outcome + response in one tx; replays return the stored response; same key + different body = 422.
- **Timeouts / unknown outcome**: a PSP timeout leaves the payment `PENDING_UNKNOWN`; a reconciler queries the PSP by our reference and resolves it. Never auto-decline or auto-retry with a new key.
- **Smart routing**: per-BIN/currency/cost rules plus health (circuit breaker per PSP); failover only for errors that guarantee no authorisation happened (connect failures), not for timeouts.
- **Webhooks**: outbox -> Kafka -> delivery service with retries and signatures (design 10).

## E - Evaluation

- Availability: stateless API x3 AZs; DB with synchronous standby; PSP outage handled by routing to a secondary acquirer.
- Consistency: strong within a payment (row + version); eventual towards ledger/analytics via outbox.
- Bottleneck: hot merchants (one marketplace = 30 % of volume) -> partition by merchant, connection pool per shard.
- Security: tokenisation keeps the main platform out of PCI scope; mTLS to PSPs; secrets in Vault.

## D - Distinctive component

The **unknown-outcome** handling: timeouts are the dangerous case in payments; the design never converts an unknown into a success or a failure without asking the PSP (status inquiry + reconciliation file).
