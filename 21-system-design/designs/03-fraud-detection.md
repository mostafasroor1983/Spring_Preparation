# 03. Real-time fraud detection

<!-- capacity: daily=80000000 peakFactor=4 recordBytes=2000 years=2 replication=3 latency=0.05 -->

![Real-time fraud detection](../diagrams/03-fraud-detection.svg)

Structured with **RESHADED**: Requirements, Estimation, Storage, High-level design, APIs, Detailed design, Evaluation, Distinctive component.

## R - Requirements

- Score every card authorisation and P2P transfer inline: APPROVE / REVIEW / DECLINE within 50 ms p99.
- Rules (velocity, geo, device) + ML model; analysts adjust rules without deploys; case management for REVIEW.
- Feedback loop: chargebacks and analyst decisions label data for retraining; explainability for regulators.

## E - Estimation

| Metric | Value | How |
|---|---|---|
| Daily events | 80,000,000 | given |
| Average TPS | 926 | daily / 86,400 |
| Peak TPS | 3,704 | average x 4 (peak factor) |
| Record size | 2,000 bytes | row + indexes + event copy |
| Peak write bandwidth | 7.4 MB/s | peak TPS x record size |
| Storage | 350.4 TB | daily x size x 365 x 2 years x 3 replicas |
| In-flight requests at peak | 186 | Little's law: peak TPS x 0.05 s latency |

## S - Storage schema

- Online feature store (Redis/Aerospike): counters per card/device/IP over sliding windows
- `decisions(txn_id, score, reasons[], model_version, rules_version, decided_at)` append-only
- Offline store (S3/Parquet) with point-in-time-correct features for training
- `rules(id, version, expression, action, active_from)` versioned

## H - High-level design

Payment flow calls the Scoring API synchronously. Scoring reads precomputed features from the online store, evaluates rules and the model, returns a decision with reasons. Events stream through Kafka into a stream processor (Flink/Kafka Streams) that updates features; decisions and outcomes land in the warehouse for training.

## A - APIs

- `POST /v1/score` {txn_id, card_token, amount, merchant, device, ip, geo} -> {decision, score, reasons}
- `POST /v1/labels` {txn_id, label: fraud|legit, source: chargeback|analyst}
- `PUT /v1/rules/{id}` (four-eyes approval, staged rollout in shadow mode)

## D - Detailed design

- **Latency budget** 50 ms: feature fetch (multi-get, 5 ms) + rules (2 ms) + model (10 ms, in-process, e.g. XGBoost/ONNX) + overhead.
- **Fail-open vs fail-closed**: if scoring times out, low-value transactions fail open (approve + async review), high-value fail closed. Decided per risk appetite, configured per segment.
- **Features**: sliding counts and sums (1 min/1 h/24 h) per card, device, IP, merchant; distinct-merchants-per-card; distance from last location. Updated by the stream processor, with the current event also added inline to avoid lag blind spots.
- **Shadow mode**: new rules/models score live traffic without acting; compare precision/recall before promotion.
- **Explainability**: return top reasons (rule ids, SHAP contributions) stored with the decision.

## E - Evaluation

- False positives cost revenue and customers; false negatives cost chargebacks: tune thresholds on expected-cost, not accuracy.
- Training/serving skew prevented by the same feature definitions online and offline (feature store).
- Hot keys (a compromised BIN) handled by sharded counters.
- Availability: scoring cluster x3 AZs; stale features acceptable for seconds.

## D - Distinctive component

**Point-in-time correct features**: training uses feature values as they were at decision time, otherwise the model learns from the future and collapses in production.
