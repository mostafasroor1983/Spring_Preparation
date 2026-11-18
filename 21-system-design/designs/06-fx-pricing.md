# 06. FX rate and quote service

<!-- capacity: daily=10000000 peakFactor=8 recordBytes=300 years=5 replication=3 latency=0.01 -->

![FX rate and quote service](../diagrams/06-fx-pricing.svg)

Structured with **RESHADED**: Requirements, Estimation, Storage, High-level design, APIs, Detailed design, Evaluation, Distinctive component.

## R - Requirements

- Stream market rates from several liquidity providers, publish customer rates with spreads per segment.
- Quote-and-lock: a customer gets a rate valid for 30 s and the conversion executes at exactly that rate.
- NFR: quote p99 < 10 ms, stale rates never served (> 2 s old), every executed rate auditable to its source tick.

## E - Estimation

| Metric | Value | How |
|---|---|---|
| Daily events | 10,000,000 | given |
| Average TPS | 116 | daily / 86,400 |
| Peak TPS | 926 | average x 8 (peak factor) |
| Record size | 300 bytes | row + indexes + event copy |
| Peak write bandwidth | 0.3 MB/s | peak TPS x record size |
| Storage | 16.4 TB | daily x size x 365 x 5 years x 3 replicas |
| In-flight requests at peak | 10 | Little's law: peak TPS x 0.01 s latency |

## S - Storage schema

- In-memory latest tick per pair (replicated), `ticks` to a time-series store
- `quotes(id, pair, side, rate, spread_bps, expires_at, source_tick_id, customer_segment)`
- `conversions(id, quote_id UNIQUE, amount_from, amount_to, executed_at)`
- `spread_config(segment, pair, bps, effective_from)` versioned

## H - High-level design

Provider adapters normalise ticks onto Kafka; the rate engine keeps the best bid/ask per pair, sanity-checks (staleness, jumps vs other providers), computes cross rates and applies segment spreads. The Quote API issues signed short-lived quotes stored in Redis + DB; conversions consume a quote exactly once and post ledger journals; treasury hedges the net exposure.

## A - APIs

- `POST /v1/quotes` {sell: EUR, buy: USD, amount} -> {quote_id, rate, expires_at}
- `POST /v1/conversions` {quote_id} (idempotent; 409 if expired or used)
- `GET /v1/rates/{pair}` (indicative only)

## D - Detailed design

- **Staleness and sanity**: reject ticks older than 2 s or moving > X bps from the median of other providers; if all sources stale, stop quoting (fail closed) rather than serve old prices.
- **Precision**: rates as BigDecimal with 6-8 dp, amounts rounded once in the target currency with a documented rounding mode; cross rates computed, never rounded mid-way (module 19 P02).
- **Quote consumption**: `UPDATE quotes SET used = true WHERE id = ? AND used = false AND expires_at > now()` = atomic single-use.
- **Arbitrage self-check**: run cycle detection on the published rate grid before publishing (module 19 P12).
- **Exposure**: every conversion updates a per-currency position; treasury hedges when thresholds are crossed.

## E - Evaluation

- Latency: everything on the quote path is in memory; DB write of the quote is async-safe because execution re-validates against the DB/Redis record.
- Risk: market moves during the 30 s lock are priced into the spread; volatile periods shorten lock windows automatically.
- Availability: rate engine active-active; quotes signed so any node can validate.
- Audit: executed conversion -> quote -> source tick -> provider.

## D - Distinctive component

**Fail closed on stale prices**: a pricing system that keeps serving the last known rate during a provider outage is a free option for arbitrageurs.
