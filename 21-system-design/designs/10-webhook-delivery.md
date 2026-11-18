# 10. Webhook delivery platform

<!-- capacity: daily=150000000 peakFactor=4 recordBytes=2000 years=1 replication=3 latency=0.5 -->

![Webhook delivery platform](../diagrams/10-webhook-delivery.svg)

Structured with **RESHADED**: Requirements, Estimation, Storage, High-level design, APIs, Detailed design, Evaluation, Distinctive component.

## R - Requirements

- Deliver signed event notifications to ~500k merchant endpoints at least once, in order per object where required.
- Retries with backoff for up to 3 days, per-endpoint isolation (one slow merchant must not delay others), replay from the dashboard.
- NFR: p95 delivery < 5 s for healthy endpoints, no event lost, endpoint secrets rotatable, full delivery logs for 30 days.

## E - Estimation

| Metric | Value | How |
|---|---|---|
| Daily events | 150,000,000 | given |
| Average TPS | 1,736 | daily / 86,400 |
| Peak TPS | 6,945 | average x 4 (peak factor) |
| Record size | 2,000 bytes | row + indexes + event copy |
| Peak write bandwidth | 13.9 MB/s | peak TPS x record size |
| Storage | 328.5 TB | daily x size x 365 x 1 years x 3 replicas |
| In-flight requests at peak | 3,473 | Little's law: peak TPS x 0.5 s latency |

## S - Storage schema

- `events(id, merchant_id, type, object_id, payload, created_at)` (from outboxes)
- `deliveries(event_id, endpoint_id, attempt, status, http_status, latency_ms, next_attempt_at)`
- `endpoints(id, merchant_id, url, secrets[], status, disabled_reason)`
- Per-endpoint queues (Kafka topic partitions keyed by endpoint id, or Redis streams)

## H - High-level design

Domain services write events via outbox -> Kafka. The fan-out service resolves subscribed endpoints and enqueues per-endpoint work keyed by endpoint id. Delivery workers sign (HMAC, timestamped) and POST with tight timeouts; failures go to a delay queue with exponential backoff and jitter; endpoints failing for days are auto-disabled with notification. Merchants verify signatures and dedupe by event id (module 19 P03).

## A - APIs

- Merchant config: `POST /v1/webhook-endpoints` {url, events[]} -> {id, secret}
- `POST /v1/events/{id}/redeliver` ; `GET /v1/webhook-endpoints/{id}/deliveries`
- Payload: {id, type, created, data} + headers `Signature: t=...,v1=...`

## D - Detailed design

- **Isolation**: per-endpoint concurrency limits and circuit breakers; a dead endpoint only grows its own backlog.
- **Ordering**: deliver in order per object id when the merchant opts in (serialise per endpoint+object); otherwise parallel and rely on `created` + idempotent consumers.
- **Retry policy**: 0, 1m, 5m, 30m, 2h, 6h, 12h, 24h ... up to 3 days, jittered; 410 Gone disables immediately; 2xx only counts as success.
- **Security**: HMAC-SHA256 with timestamp (replay window), dual secrets during rotation, SSRF protection (no private IP ranges, DNS rebinding checks), egress via fixed IPs merchants can allow-list.
- **Thin events option**: send only ids and let merchants fetch the object: smaller payloads, always-fresh data, fewer PII concerns.

## E - Evaluation

- At-least-once by design; exactly-once effect is the merchant's job (event id dedup), documented loudly.
- Throughput: 150 M deliveries/day ~ 7k/s at peak, horizontally scaled workers; HTTP connection pooling per host.
- Observability: per-endpoint success rate, latency, backlog age; merchant-facing delivery logs.
- Cost control: payload size limits, backlog caps per endpoint.

## D - Distinctive component

**Per-endpoint isolation** (keyed queues + concurrency caps + breakers): the property that prevents one slow merchant from turning into a platform-wide delivery outage.
