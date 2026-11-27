# 17-testing: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.testing` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [02-rest-api](../02-rest-api/STUDY-ORDER.md), [05-jpa-ledger](../05-jpa-ledger/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_domain["01 Pure unit tests: fees and payments"]
  end
  subgraph Core["Core"]
    p02_persistence["02 JPA slice tests"]
    p03_client["03 HTTP client slice tests"]
    p04_service["04 Unit tests with mocks and a fixed clock"]
  end
  subgraph Integration["Integration"]
    p05_web["05 Web slice and full-flow tests"]
  end
  p01_domain --> p02_persistence
  p01_domain --> p04_service
  p02_persistence --> p04_service
  p03_client --> p04_service
  p04_service --> p05_web
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_domain` | Pure unit tests: fees and payments | @ParameterizedTest tables, property checks | n/a | n/a | `02`, `04` | `FeeCalculatorTest`, `PaymentControllerSliceTest`, `PaymentFlowIntegrationTest`, `PaymentRepositorySliceTest`, `PaymentServiceUnitTest`, `PostgresContainerTest` |
| 02 | `p02_persistence` | JPA slice tests | @DataJpaTest, TestEntityManager, flush to hit constraints | `01` | n/a | `04` | `PaymentFlowIntegrationTest`, `PaymentRepositorySliceTest`, `PaymentServiceUnitTest` |
| 03 | `p03_client` | HTTP client slice tests | @RestClientTest, MockRestServiceServer, every PSP fault code | n/a | n/a | `04` | `PaymentFlowIntegrationTest`, `PaymentServiceUnitTest`, `PostgresContainerTest`, `PspClientRestClientTest` |
| 04 | `p04_service` | Unit tests with mocks and a fixed clock | Mockito, ArgumentCaptor, verifyNoInteractions, Clock.fixed | `01`, `02`, `03` | n/a | `05` | `PaymentControllerSliceTest`, `PaymentFlowIntegrationTest`, `PaymentServiceUnitTest`, `PostgresContainerTest` |
| 05 | `p05_web` | Web slice and full-flow tests | @WebMvcTest, @SpringBootTest with @SpyBean fault injection, Testcontainers | `04` | n/a | n/a | `PaymentControllerSliceTest` |

Module root `com.fintech.testing`: `TestingApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Pure unit tests: fees and payments** (`p01_domain`): FeeCalculatorTest green; add a boundary row.

### Stage 2: Core

- [ ] **02 JPA slice tests** (`p02_persistence`): PaymentRepositorySliceTest green.
- [ ] **03 HTTP client slice tests** (`p03_client`): PspClientRestClientTest green.
- [ ] **04 Unit tests with mocks and a fixed clock** (`p04_service`): PaymentServiceUnitTest green, including cut-off and weekend rolling.

### Stage 3: Integration

- [ ] **05 Web slice and full-flow tests** (`p05_web`): PaymentControllerSliceTest and PaymentFlowIntegrationTest green.
