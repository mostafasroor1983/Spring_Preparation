# 13-microservice-patterns: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.microservices` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [02-rest-api](../02-rest-api/STUDY-ORDER.md), [12-resilience](../12-resilience/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_ledger["01 Provider service (ledger)"]
    p02_payments["02 Consumer service (payments)"]
    p02_payments_p01_domain["02.01 Payments domain model"]
  end
  subgraph Core["Core"]
    p02_payments_p02_client["02.02 Declarative client (OpenFeign)"]
    p02_payments_p03_acl["02.03 Anti-corruption layer"]
    p02_payments_p04_bff["02.04 Backend for frontend"]
  end
  subgraph Advanced["Advanced"]
    p02_payments_p05_strangler["02.05 Strangler fig migration"]
    p03_sidecar["03 Sidecar / ambassador"]
  end
  p02_payments_p01_domain --> p02_payments_p03_acl
  p02_payments_p02_client --> p02_payments_p04_bff
  p02_payments_p01_domain --> p02_payments_p05_strangler
  p02_payments_p02_client --> p02_payments_p05_strangler
  p02_payments_p03_acl --> p02_payments_p05_strangler
  p01_ledger -.-> p02_payments
  p01_ledger -.-> p02_payments_p02_client
  p02_payments_p02_client -.-> p03_sidecar
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_ledger` | Provider service (ledger) | a standalone Boot service registered in discovery | n/a | n/a | `02`, `02.02` | `ApiGatewayTest`, `EurekaDiscoveryTest`, `FeignBffStranglerTest`, `LedgerProviderContractTest` |
| 02 | `p02_payments` | Consumer service (payments) | second deployable, configuration via Config Server | n/a | `01` (it calls the ledger service) | n/a | `ConfigServerTest`, `EurekaDiscoveryTest`, `FeignBffStranglerTest`, `PaymentsConsumerContractTest` |
| 02.01 | `p02_payments.p01_domain` | Payments domain model | the model the anti-corruption layer translates into | n/a | n/a | `02.03`, `02.05` | `AntiCorruptionLayerTest`, `FeignBffStranglerTest` |
| 02.02 | `p02_payments.p02_client` | Declarative client (OpenFeign) | @FeignClient, load balancing, error decoder, timeouts | n/a | `01` (the provider it calls by logical name) | `02.04`, `02.05`, `03` | `EurekaDiscoveryTest`, `FeignBffStranglerTest`, `PaymentsConsumerContractTest` |
| 02.03 | `p02_payments.p03_acl` | Anti-corruption layer | legacy codes, minor units and statuses translated and validated at the boundary | `02.01` | n/a | `02.05` | `AntiCorruptionLayerTest` |
| 02.04 | `p02_payments.p04_bff` | Backend for frontend | parallel fan-out, critical vs optional data, graceful degradation | `02.02` | n/a | n/a | `FeignBffStranglerTest` |
| 02.05 | `p02_payments.p05_strangler` | Strangler fig migration | config-driven, sticky percentage rollout behind a facade | `02.01`, `02.02`, `02.03` | n/a | n/a | `FeignBffStranglerTest` |
| 03 | `p03_sidecar` | Sidecar / ambassador | out-of-process correlation ids, timeouts, idempotent-only retries, 502/504 mapping | n/a | `02.02` (the same concerns, moved out of the client library) | n/a | `SidecarProxyTest` |

Module root `com.fintech.microservices`: no classes. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Provider service (ledger)** (`p01_ledger`): LedgerProviderContractTest green.
- [ ] **02 Consumer service (payments)** (`p02_payments`): ConfigServerTest and EurekaDiscoveryTest green.
- [ ] **02.01 Payments domain model** (`p02_payments.p01_domain`): Explain why the domain model must not mirror the legacy record.

### Stage 2: Core

- [ ] **02.02 Declarative client (OpenFeign)** (`p02_payments.p02_client`): feignResolvesLogicalServiceNameAndDecodesBigDecimalMoney green; PaymentsConsumerContractTest green.
- [ ] **02.03 Anti-corruption layer** (`p02_payments.p03_acl`): AntiCorruptionLayerTest green.
- [ ] **02.04 Backend for frontend** (`p02_payments.p04_bff`): BFF tests in FeignBffStranglerTest green.

### Stage 3: Advanced

- [ ] **02.05 Strangler fig migration** (`p02_payments.p05_strangler`): stranglerRoutesByMigrationPlanStickyPerCustomer green.
- [ ] **03 Sidecar / ambassador** (`p03_sidecar`): SidecarProxyTest green; argue mesh vs library.
