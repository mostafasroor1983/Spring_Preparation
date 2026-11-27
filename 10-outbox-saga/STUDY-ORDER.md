# 10-outbox-saga: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.outbox` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [07-transaction-integrity](../07-transaction-integrity/STUDY-ORDER.md), [09-kafka](../09-kafka/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_broker["01 Message contract and in-memory broker"]
    p02_outbox["02 Transactional outbox and polling relay"]
    p03_domain["03 Business change + outbox in one transaction"]
  end
  subgraph Core["Core"]
    p04_cdc["04 CDC alternative (Debezium envelope)"]
    p05_inbox["05 Inbox de-duplication"]
  end
  subgraph Advanced["Advanced"]
    p06_saga_orchestration["06 Orchestrated saga"]
    p07_saga_choreography["07 Choreographed saga"]
  end
  p01_broker --> p02_outbox
  p02_outbox --> p03_domain
  p01_broker --> p04_cdc
  p01_broker --> p05_inbox
  p03_domain --> p06_saga_orchestration
  p01_broker --> p07_saga_choreography
  p03_domain --> p07_saga_choreography
  p02_outbox -.-> p04_cdc
  p02_outbox -.-> p05_inbox
  p06_saga_orchestration -.-> p07_saga_choreography
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_broker` | Message contract and in-memory broker | message envelope, redelivery | n/a | n/a | `02`, `04`, `05`, `07` | `OutboxInboxTest` |
| 02 | `p02_outbox` | Transactional outbox and polling relay | dual-write problem, outbox table, relay in seq order | `01` | n/a | `03`, `04`, `05` | `OutboxInboxTest` |
| 03 | `p03_domain` | Business change + outbox in one transaction | atomic state change and event intent | `02` | n/a | `06`, `07` | `OutboxInboxTest`, `SagaTest` |
| 04 | `p04_cdc` | CDC alternative (Debezium envelope) | log-based publishing, outbox event router | `01` | `02` (replaces the polling relay) | n/a | `OutboxInboxTest` |
| 05 | `p05_inbox` | Inbox de-duplication | processed-message table per consumer, effect + dedup in one transaction | `01` | `02` (the relay is at-least-once, so consumers must de-duplicate) | n/a | `OutboxInboxTest` |
| 06 | `p06_saga_orchestration` | Orchestrated saga | persisted saga state, compensation in reverse, crash resume | `03` | n/a | `07` | `SagaTest` |
| 07 | `p07_saga_choreography` | Choreographed saga | event chain between services, compensation by events | `01`, `03` | `06` (compare control flow and observability) | n/a | `SagaTest` |

Module root `com.fintech.outbox`: `ClockConfig`, `OutboxSagaApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Message contract and in-memory broker** (`p01_broker`): Explain at-least-once delivery.
- [ ] **02 Transactional outbox and polling relay** (`p02_outbox`): relayPublishesInSequenceOrderAndMarksRows green.
- [ ] **03 Business change + outbox in one transaction** (`p03_domain`): outboxRowIsWrittenAtomicallyWithTheBusinessChange green.

### Stage 2: Core

- [ ] **04 CDC alternative (Debezium envelope)** (`p04_cdc`): cdcEnvelopeFromDebeziumIsRoutedLikeTheRelayWould green; compare relay vs CDC.
- [ ] **05 Inbox de-duplication** (`p05_inbox`): both relay-crash and broker-redelivery failure-injection tests green.

### Stage 3: Advanced

- [ ] **06 Orchestrated saga** (`p06_saga_orchestration`): orchestration tests in SagaTest green, including crash + resume.
- [ ] **07 Choreographed saga** (`p07_saga_choreography`): choreography tests in SagaTest green; argue orchestration vs choreography for money.
