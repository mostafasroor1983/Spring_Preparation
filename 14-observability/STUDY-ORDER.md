# 14-observability: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.observability` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [02-rest-api](../02-rest-api/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_web["01 Context propagation: correlation ids and observed clients"]
  end
  subgraph Core["Core"]
    p02_payment["02 Instrumented business flow"]
  end
  subgraph Advanced["Advanced"]
    p03_slo["03 SLIs, SLOs and burn-rate alerting"]
  end
  p01_web --> p02_payment
  p02_payment -.-> p03_slo
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_web` | Context propagation: correlation ids and observed clients | validated correlation id, MDC, observed RestClient.Builder | n/a | n/a | `02` | n/a |
| 02 | `p02_payment` | Instrumented business flow | Observation API (timer + span + logs), business metrics, trace across services | `01` | n/a | `03` | `TracingAndCorrelationTest` |
| 03 | `p03_slo` | SLIs, SLOs and burn-rate alerting | good/valid SLIs, error budgets, multi-window multi-burn-rate rules | n/a | `02` (computes SLIs from the meters that flow produces) | n/a | `BurnRateAlerterTest`, `MetricsAndSloTest` |

Module root `com.fintech.observability`: `ObservabilityApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Context propagation: correlation ids and observed clients** (`p01_web`): missingOrMaliciousCorrelationIdIsReplaced green.

### Stage 2: Core

- [ ] **02 Instrumented business flow** (`p02_payment`): oneTraceSpansServerCustomClientAndDownstreamServerSpans and businessMetricsTimersAndSloSlisAreRecorded green.

### Stage 3: Advanced

- [ ] **03 SLIs, SLOs and burn-rate alerting** (`p03_slo`): BurnRateAlerterTest green; derive 14.4 on paper.
