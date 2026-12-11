# Study roadmap: dependency-ordered packages

> Generated from tools/study-order/curriculum.py by tools/study-order/generate.py. Do not edit by hand.

## Numbering convention

- Every package below a module's root package is named `pNN_topic`: `p` (Java identifiers cannot start with a digit), a two-digit number, an underscore and a lower-case topic, for example `com.fintech.integrity.p03_ledger`.
- Numbers start at `01` under each parent and have no gaps, so file trees, IDEs, javadoc and `ls` all sort in study order.
- Nested packages are numbered at every level and shown as dotted labels: `p02_payments.p05_strangler` is **02.05**.
- The module root package holds only the entry point (`*Application`) and wiring such as `ClockConfig`. It may use any package; no package may use it.
- Each numbered package has a `package-info.java` with its title, prerequisites, dependants and checkpoint, and each module has a `STUDY-ORDER.md`.
- Each module has a `MISCONCEPTIONS.md` (myth, why it fails, minimal example, rule, proving test). The generator checks that every cited test exists.
- Test-only harness packages outside the module root (`com.fintech.fixtures`, `com.fintech.eurekatest`, ...) stay unnumbered on purpose: they must sit outside component scanning.

## Dependency rules (enforced)

1. **A package depends only on lower-numbered packages.** At the first level where two package paths differ, the dependency has the lower number. Since every edge points backwards, the order is a topological sort of a DAG and a cycle is impossible.
2. **Two kinds of edges, same rule.** Code edges (imports and fully-qualified references) are extracted from `src/main/java`. Concept edges ("you need idea X first") are declared in `tools/study-order/curriculum.py`.
3. **No dependency on the module root or on an ancestor package.** Shared types move into an early numbered package instead.
4. **Stages list every package once, in order**, and every test named in a checkpoint must exist.

Enforcement: `PackageDagTest` (module 18, runs with `mvn test`) checks rules 1 and 3 and the naming on every build. `python3 tools/study-order/generate.py --check` (CI) also checks concept edges, stages and checkpoints, and fails if a generated file is stale.

## Cycle analysis and refactoring

The extracted package graphs were acyclic in all 21 modules before renumbering. Four edges pointed from a lower layer to a higher one; they would have forced a numbering where foundations depend on later topics, so they were refactored first:

| Module | Problem | Fix |
|---|---|---|
| 02 | `service` used the web DTOs and the `error` package that also held the web exception handler | New `p02_domain` (`Payment`, `NewPayment`, domain exceptions). The web layer maps DTOs to commands and back. |
| 03 | `api` used `SecurityConfig.rolesOf`, a static helper in the filter-chain configuration | Moved to `JwtService.rolesOf` in `p01_jwt`: both directions of the role/claim mapping live in the token layer. |
| 07 | `idempotency` and `effects` imported `DuplicateKeys` from the module root, which (through component scanning) depends on everything | Extracted into the foundational `p01_support`. |
| 14 | `payment` used `web.CorrelationIdFilter` | Not an inversion once ordered: `web` is propagation plumbing and became `p01_web`. |

Modules that kept every class in their root package (09, 16, 17, 18, 20, 21) were split into numbered packages along the same rules. Single-target tests moved next to the package they exercise; cross-package scenario tests stay in the module root.

## Cross-module stages

Module numbers are already dependency-ordered: a module only lists lower-numbered modules as prerequisites. References to later modules in READMEs are forward pointers ("goes deeper later"), not prerequisites.

### S1 Spring core

| Module | Prerequisites | Package stages |
|---|---|---|
| [01-boot-foundations](01-boot-foundations/STUDY-ORDER.md) | none | Foundations (01) → Core (02) → Advanced (03) |
| [02-rest-api](02-rest-api/STUDY-ORDER.md) | 01 | Foundations (01, 02) → Core (03, 04) → Integration (05) |
| [03-security](03-security/STUDY-ORDER.md) | 02 | Foundations (01) → Core (02, 03) → Integration (04) |
| [04-spring-internals](04-spring-internals/STUDY-ORDER.md) | 01 | Foundations (01) → Core (02) → Advanced (03) |
| [05-jpa-ledger](05-jpa-ledger/STUDY-ORDER.md) | 04 | Foundations (01) → Core (02, 03) |

**Checkpoint before the next stage:** You can explain auto-configuration, proxies and @Transactional, and build a validated, secured, persistent REST API.

### S2 Data correctness

| Module | Prerequisites | Package stages |
|---|---|---|
| [06-db-deep-dive](06-db-deep-dive/STUDY-ORDER.md) | 05 | Foundations (01, 02) → Core (03) → Advanced (04) |
| [07-transaction-integrity](07-transaction-integrity/STUDY-ORDER.md) | 04, 06 | Foundations (01, 02) → Core (03, 04, 05) → Advanced (06, 07) |
| [08-data-scaling](08-data-scaling/STUDY-ORDER.md) | 05, 07 | Read scaling (01, 02) → Write scaling (03, 04) → Advanced (05, 06) |

**Checkpoint before the next stage:** You can reason about isolation, locking, idempotency and double-entry, and choose a scaling pattern with its consistency cost.

### S3 Distributed messaging and coordination

| Module | Prerequisites | Package stages |
|---|---|---|
| [09-kafka](09-kafka/STUDY-ORDER.md) | 07 | Foundations (01, 02) → Core (03, 04) → Advanced (05) |
| [10-outbox-saga](10-outbox-saga/STUDY-ORDER.md) | 07, 09 | Foundations (01, 02, 03) → Core (04, 05) → Advanced (06, 07) |
| [11-coordination](11-coordination/STUDY-ORDER.md) | 06 | Foundations (01) → Core (02, 03) → Advanced (04, 05) |

**Checkpoint before the next stage:** You can move money across services exactly-once in effect: Kafka semantics, outbox/inbox, sagas, fenced locks.

### S4 Production readiness

| Module | Prerequisites | Package stages |
|---|---|---|
| [12-resilience](12-resilience/STUDY-ORDER.md) | 02 | Core (01) → Advanced (02) |
| [13-microservice-patterns](13-microservice-patterns/STUDY-ORDER.md) | 02, 12 | Foundations (01, 02, 02.01) → Core (02.02, 02.03, 02.04) → Advanced (02.05, 03) |
| [14-observability](14-observability/STUDY-ORDER.md) | 02 | Foundations (01) → Core (02) → Advanced (03) |
| [15-concurrency](15-concurrency/STUDY-ORDER.md) | 06 | Foundations (01) → Core (02, 03) → Advanced (04) |
| [16-docker-k8s](16-docker-k8s/STUDY-ORDER.md) | 01, 14 | Core (01, 02) → Advanced (03) |

**Checkpoint before the next stage:** You can keep a payments service alive and observable under failure, load and deploys.

### S5 Delivery

| Module | Prerequisites | Package stages |
|---|---|---|
| [17-testing](17-testing/STUDY-ORDER.md) | 02, 05 | Foundations (01) → Core (02, 03, 04) → Integration (05) |
| [18-cicd](18-cicd/STUDY-ORDER.md) | 16, 17 | Core (01) → Advanced (02) |

**Checkpoint before the next stage:** You can prove behaviour with the right test at the right layer and ship it through gated, progressive delivery.

### S6 Interview rounds

| Module | Prerequisites | Package stages |
|---|---|---|
| [19-fintech-problems](19-fintech-problems/STUDY-ORDER.md) | 07 | Money basics (01, 02, 03, 04, 05, 06) → Validation and rules (07, 08, 09) → Algorithms on money (10, 11, 12, 13) → Workflows and operations (14, 15, 16, 17, 18, 19, 20) |
| [20-live-coding](20-live-coding/STUDY-ORDER.md) | 07, 15 | Warm-up (01, 02) → Core (03) → Advanced (04) |
| [21-system-design](21-system-design/STUDY-ORDER.md) | 07, 08, 10, 12 | Core (01) |

**Checkpoint before the next stage:** You can solve fintech coding problems live and run a 45-minute RESHADED system design.

## Maintaining the order

1. Add or move a class. If it needs a new topic, create the next `pNN_` package (or renumber, keeping 01..N contiguous).
2. Add the package to `tools/study-order/curriculum.py` with its title, concept prerequisites, stage and checkpoint.
3. Run `python3 tools/study-order/generate.py`. It refuses to write anything while a rule is violated.
4. `mvn test` runs `PackageDagTest`; CI runs the generator with `--check`.
