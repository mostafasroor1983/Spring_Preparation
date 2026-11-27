# 02-rest-api: study order

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

Packages under `com.fintech.rest` are numbered in dependency order: a package only builds on lower-numbered packages, so reading them in number order never needs a concept you have not met. Convention and rules: [STUDY-ROADMAP.md](../STUDY-ROADMAP.md).

**Module prerequisites:** [01-boot-foundations](../01-boot-foundations/STUDY-ORDER.md).

## Dependency graph

Arrows point from prerequisite to dependent. Solid: code dependency (import), extracted from the sources. Dashed: concept prerequisite, declared in curriculum.py.

```mermaid
flowchart LR
  subgraph Foundations["Foundations"]
    p01_validation["01 Custom Bean Validation constraints"]
    p02_domain["02 Domain model and domain errors"]
  end
  subgraph Core["Core"]
    p03_service["03 Idempotent application service"]
    p04_web["04 HTTP API: DTOs, status codes, RFC 7807"]
  end
  subgraph Integration["Integration"]
    p05_openapi["05 API documentation (OpenAPI)"]
  end
  p02_domain --> p03_service
  p01_validation --> p04_web
  p02_domain --> p04_web
  p03_service --> p04_web
  p04_web -.-> p05_openapi
```

## Packages

| # | Package | Title | Introduces | Builds on (code) | Builds on (concept) | Used by | Tests |
|---|---|---|---|---|---|---|---|
| 01 | `p01_validation` | Custom Bean Validation constraints | @Constraint + ConstraintValidator (@ValidCurrency) | n/a | n/a | `04` | n/a |
| 02 | `p02_domain` | Domain model and domain errors | domain records independent of HTTP, BusinessRuleException vs PaymentNotFoundException | n/a | n/a | `03`, `04` | `PaymentControllerWebMvcTest` |
| 03 | `p03_service` | Idempotent application service | idempotency key with atomic computeIfAbsent, business rule enforcement | `02` | n/a | `04` | `PaymentControllerWebMvcTest` |
| 04 | `p04_web` | HTTP API: DTOs, status codes, RFC 7807 | @Valid/@Validated, DTO mapping, ProblemDetail, ResponseEntityExceptionHandler, 201 + Location | `01`, `02`, `03` | `01` (DTO fields use @ValidCurrency) | `05` | `PaymentControllerWebMvcTest` |
| 05 | `p05_openapi` | API documentation (OpenAPI) | springdoc OpenAPI bean, annotations, /v3/api-docs as a tested artifact | n/a | `04` (documents the controller and its problem responses) | n/a | n/a |

Module root `com.fintech.rest`: `RestApiApplication`. The root holds only the entry point and wiring: it may use every package, and no package may depend on it.

## Stages and checkpoints

Finish every checkpoint in a stage before starting the next one: the next stage builds on it.

### Stage 1: Foundations

- [ ] **01 Custom Bean Validation constraints** (`p01_validation`): Write a constraint for IBAN shape and explain why it returns true for null.
- [ ] **02 Domain model and domain errors** (`p02_domain`): Explain why the service must not see request/response DTOs.

### Stage 2: Core

- [ ] **03 Idempotent application service** (`p03_service`): idempotentCreateReturnsSamePaymentForSameKey green; explain what the persistent version (module 07) adds.
- [ ] **04 HTTP API: DTOs, status codes, RFC 7807** (`p04_web`): PaymentControllerWebMvcTest green; map 400 vs 422 vs 409 without notes.

### Stage 3: Integration

- [ ] **05 API documentation (OpenAPI)** (`p05_openapi`): openApiDocumentIsServed green; argue code-first vs design-first.
