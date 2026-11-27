# 12-resilience: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.resilience` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [02-rest-api](../02-rest-api/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Core["Core"]
    p01_psp["01 Resilient PSP calls"]
  end
  subgraph Advanced["Advanced"]
    p02_shedding["02 Load shedding and admission control"]
  end
  p01_psp -.-> p02_shedding
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_psp` | Resilient PSP calls | timeouts, retry with backoff, circuit breaker, bulkhead, time limiter, honest fallbacks, aspect order | n/a | n/a | `02` | `CircuitBreakerBulkheadTimeoutTest`, `ResilientPaymentServiceSpringTest`, `RetryBackoffJitterTest` |
| 02 | `p02_shedding` | Load shedding and admission control | priority permits, 503 + Retry-After, no queueing | n/a | `01` (per-dependency protection first, global protection second) | n/a | `LoadSheddingFilterTest`, `LoadSheddingTest` |

Module root `com.fintech.resilience`: `ResilienceApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Core

- [ ] **01 Resilient PSP calls** (`p01_psp`): ResilientPaymentServiceSpringTest and CircuitBreakerBulkheadTimeoutTest green; explain fallback-on-outermost-annotation.

### Stage 2: Advanced

- [ ] **02 Load shedding and admission control** (`p02_shedding`): LoadSheddingTest and LoadSheddingFilterTest green.
