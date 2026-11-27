# 09-kafka: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.kafka` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [07-transaction-integrity](../07-transaction-integrity/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_model["01 Events and topics"]
    p02_config["02 Producer, consumer and error-handling configuration"]
  end
  subgraph Core["Core"]
    p03_producer["03 Keyed publishing and ordering"]
    p04_consumer["04 Consumers, retries and dead letters"]
  end
  subgraph Advanced["Advanced"]
    p05_transactions["05 Kafka transactions"]
  end
  p01_model --> p02_config
  p01_model --> p03_producer
  p01_model --> p04_consumer
  p01_model --> p05_transactions
  p02_config -.-> p03_producer
  p02_config -.-> p04_consumer
  p02_config -.-> p05_transactions
  p03_producer -.-> p05_transactions
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_model` | Events and topics | keyed event payload, topic and partition layout | n/a | n/a | `02`, `03`, `04`, `05` | `EmbeddedKafkaTest`, `PaymentConsumerUnitTest` |
| 02 | `p02_config` | Producer, consumer and error-handling configuration | idempotent producer, read_committed consumer, DefaultErrorHandler, explicit DLT | `01` | n/a | `03`, `04`, `05` | n/a |
| 03 | `p03_producer` | Keyed publishing and ordering | partitioner, per-key ordering, send futures | `01` | `02` (uses the idempotent KafkaTemplate) | `05` | n/a |
| 04 | `p04_consumer` | Consumers, retries and dead letters | @KafkaListener, blocking retries, poison pills | `01` | `02` (retry and DLT behaviour comes from the container factory) | n/a | `PaymentConsumerUnitTest` |
| 05 | `p05_transactions` | Kafka transactions | executeInTransaction, aborted writes invisible to read_committed | `01` | `02` (transactional producer factory); `03` (plain publishing first) | n/a | n/a |

Module root `com.fintech.kafka`: `KafkaApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Events and topics** (`p01_model`): Explain why the key is accountId.
- [ ] **02 Producer, consumer and error-handling configuration** (`p02_config`): idempotentProducerIsConfigured green; explain acks=all + min.insync.replicas.

### Stage 2: Core

- [ ] **03 Keyed publishing and ordering** (`p03_producer`): sameKeyAlwaysLandsOnTheSamePartitionAndIsConsumedInOrder green.
- [ ] **04 Consumers, retries and dead letters** (`p04_consumer`): PaymentConsumerUnitTest and the poison-pill DLT test green.

### Stage 3: Advanced

- [ ] **05 Kafka transactions** (`p05_transactions`): failureInjection_abortedTransactionIsInvisibleToReadCommittedConsumers green; explain why this is not DB+Kafka atomicity.
