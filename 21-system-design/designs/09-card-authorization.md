# 09. Card issuing: authorisation processing

<!-- capacity: daily=40000000 peakFactor=6 recordBytes=1200 years=7 replication=3 latency=0.08 -->

![Card issuing: authorisation processing](../diagrams/09-card-authorization.svg)

Structured with **RESHADED**: Requirements, Estimation, Storage, High-level design, APIs, Detailed design, Evaluation, Distinctive component.

## R - Requirements

- As a card issuer, answer ISO 8583 authorisation requests from the card network within 100 ms.
- Place holds on available balance, handle incremental auths, reversals, clearing (presentment) days later, and stand-in when systems degrade.
- NFR: 99.999 % availability for auth (the network declines on timeout), exact balance holds, PCI DSS, full audit.

## E - Estimation

| Metric | Value | How |
|---|---|---|
| Daily events | 40,000,000 | given |
| Average TPS | 463 | daily / 86,400 |
| Peak TPS | 2,778 | average x 6 (peak factor) |
| Record size | 1,200 bytes | row + indexes + event copy |
| Peak write bandwidth | 3.3 MB/s | peak TPS x record size |
| Storage | 367.9 TB | daily x size x 365 x 7 years x 3 replicas |
| In-flight requests at peak | 223 | Little's law: peak TPS x 0.08 s latency |

## S - Storage schema

- `card_accounts(id, available, ledger_balance, version)` - available = ledger - holds
- `authorizations(id, card_id, network_ref UNIQUE, amount, currency, mcc, status, expires_at)`
- `clearing_records(network_ref, amount, cleared_at)` from daily network files
- Card controls/limits cached in memory; PAN only in the HSM-backed vault (tokens elsewhere)

## H - High-level design

Network gateway (ISO 8583 over TCP, HSM for PIN/cryptogram checks) -> Auth engine: validate card, controls, fraud score (design 03), then atomically reserve available balance and record the hold. Clearing files later convert holds into ledger postings (amount may differ: tips, FX). Expired holds release automatically. Stand-in processing approves low-risk auths under limits when the core is down and replays later.

## A - APIs

- Network: 0100/0110 authorisation, 0400/0410 reversal, 0120 advice (stand-in), incremental auths
- Internal: `POST /v1/holds`, `POST /v1/holds/{id}/release`, `POST /v1/clearing/files`
- Cardholder app: real-time push of auth decisions and controls (freeze card, MCC blocks)

## D - Detailed design

- **Atomic hold**: `UPDATE card_accounts SET available = available - :amt WHERE id = :id AND available >= :amt` (no read-modify-write race); hold row inserted in the same tx; idempotent on network_ref.
- **Clearing mismatch**: cleared amount differs from auth (restaurant tip +20 %, FX): post the cleared amount, release the hold, tolerate up to the scheme's limits; force-posts without auth are allowed by scheme rules.
- **Stand-in (STIP)**: if the core misses the 80 ms budget, an edge cache with per-card offline limits answers; advices (0120) reconcile later. Better a bounded risk than a network decline.
- **Hold expiry**: scheduled release after 7-30 days by MCC (hotels/car rental longer).
- **Latency**: in-memory card/controls cache, single DB round-trip for the hold, fraud score with strict timeout and fail-open rules for low amounts.

## E - Evaluation

- Availability is revenue: active-active across regions with card partitioning; the network itself retries to an alternate endpoint.
- Consistency: holds strongly consistent per card (single partition owner); ledger eventually consistent after clearing.
- Risk: stand-in limits cap exposure; velocity rules at the edge.
- Compliance: HSM for keys, tokenised PANs, segmented PCI zone.

## D - Distinctive component

**Two-phase money (hold then clear)** with amounts that legitimately differ between phases, plus stand-in processing: the defining shape of card issuing.
