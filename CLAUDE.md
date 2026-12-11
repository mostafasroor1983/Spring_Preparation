# CLAUDE.md: Spring Boot fintech interview kit

Maven multi-module repo `com.fintech.interview:spring-boot-interview-prep:1.0.0`. 21 runnable, tested modules; package `com.fintech.<x>` per module.

## Commands

| Goal | Command |
|---|---|
| Everything, no Docker | `mvn test` |
| One module | `mvn -q test -pl 06-db-deep-dive` |
| Docker-backed tests (06, 07, 09, 11, 17) | `mvn test -Ptestcontainers -pl 06-db-deep-dive,07-transaction-integrity,09-kafka,11-coordination,17-testing` (Docker Desktop must be running) |
| Spring Cloud Gateway test (13) | `mvn test -Pgateway -pl 13-microservice-patterns` |
| One test | `mvn -q test -pl 07-transaction-integrity -Dtest=IdempotencyTest` |
| Coverage report | `mvn test` then open `<module>/target/site/jacoco/index.html` |
| Regenerate system-design docs/SVGs | `python3 21-system-design/generate_designs.py 21-system-design` |
| Regenerate / check study order | `python3 tools/study-order/generate.py` (`--check` in CI) |

Build with **JDK 17** (`export JAVA_HOME=$(/usr/libexec/java_home -v 17)`). JDK 21 also works and additionally runs the virtual-thread test in module 15.

## Modules

| # | Module | Package | Focus |
|---|---|---|---|
| 01 | `01-boot-foundations` | `com.fintech.boot` | auto-configuration, conditions, profiles, validated `@ConfigurationProperties` |
| 02 | `02-rest-api` | `com.fintech.rest` | Bean Validation, RFC 7807 `ProblemDetail`, OpenAPI, idempotent POST |
| 03 | `03-security` | `com.fintech.security` | JJWT, RBAC, method security, OAuth2 resource server, real mTLS handshake |
| 04 | `04-spring-internals` | `com.fintech.internals` | 30 Q&A tests: lifecycle, proxies, `@Transactional` |
| 05 | `05-jpa-ledger` | `com.fintech.jpa` | Flyway, `@Version`, immutable ledger |
| 06 | `06-db-deep-dive` | `com.fintech.db` | HikariCP, isolation anomalies, locking, SKIP LOCKED, N+1, deadlocks, chaos datasource |
| 07 | `07-transaction-integrity` | `com.fintech.integrity` | double-entry, idempotency keys, hash-chained audit, reconciliation, 2PC vs saga, exactly-once effects |
| 08 | `08-data-scaling` | `com.fintech.scaling` | CQRS, event sourcing, sharding, read replicas + RYW, multi-tenancy, caching |
| 09 | `09-kafka` | `com.fintech.kafka` | ordering, idempotent producer, retries, DLT, transactions (embedded KRaft broker) |
| 10 | `10-outbox-saga` | `com.fintech.outbox` | outbox + relay + CDC envelope, inbox dedup, orchestrated and choreographed sagas |
| 11 | `11-coordination` | `com.fintech.coordination` | fenced locks (memory + Redis Lua), DB lease leader election, ShedLock, consistent hashing, token bucket |
| 12 | `12-resilience` | `com.fintech.resilience` | timeouts, retry + jitter, circuit breaker, bulkhead, time limiter, load shedding |
| 13 | `13-microservice-patterns` | `com.fintech.microservices` | Eureka, Feign, gateway (MVC), BFF, config server, strangler, sidecar, ACL, contract tests |
| 14 | `14-observability` | `com.fintech.observability` | Micrometer Observation, OTel tracing, correlation ids, Prometheus, burn-rate SLO alerts |
| 15 | `15-concurrency` | `com.fintech.concurrency` | CompletableFuture, virtual threads (reflective), thread-safety, deadlock-safe transfer |
| 16 | `16-docker-k8s` | `com.fintech.platform` | probes, graceful shutdown, Dockerfile, K8s manifests, HPA maths, manifest lint tests |
| 17 | `17-testing` | `com.fintech.testing` | unit, slices, `@RestClientTest`, `@SpyBean` faults, Testcontainers (`@DynamicPropertySource`) |
| 18 | `18-cicd` | `com.fintech.cicd` | `.github/workflows/ci.yml`, JaCoCo gate, SemVer, canary gate |
| 19 | `19-fintech-problems` | `com.fintech.problems.pNN` | 20 problems, code + test + README each (`problems/NN-*/README.md`) |
| 20 | `20-live-coding` | `com.fintech.livecoding` | LRU, hit counter, streams, bank transfer |
| 21 | `21-system-design` | `com.fintech.systemdesign` | 10 RESHADED designs + SVGs, capacity estimator, doc validation tests |

Every module has `README.md` (quick reference: trade-offs + interview Q&A), `MISCONCEPTIONS.md` (myth → why it fails → wrong/right example → rule → `**Proven by:**` real tests; `generate.py --check` fails on a citation that does not exist), `INTERVIEW-GUIDE.md` (deep-dive study guide: pitch, concepts tied to code and tests, pitfalls, graded Q&A, drills; indexed in root `INTERVIEW-GUIDES.md`), `src/main/resources/application.yml`, and JUnit 5 tests. When code changes, keep both docs in sync with the class and test names they cite. Failure-injection tests are named `failureInjection_*` (modules 06-12 and others).

## Package numbering (dependency order)

Packages below each module root are named `pNN_topic` (nested: `p02_payments.p05_strangler` = 02.05), numbered 01..N without gaps, in topological order of their dependencies. Full rules: `STUDY-ROADMAP.md`; per module: `<module>/STUDY-ORDER.md`.

- A package may depend only on lower-numbered packages (compared at the first level where the paths differ), never on its module root or an ancestor. Module roots hold only `*Application` and wiring (`ClockConfig`).
- Need a shared type in an early package? Put it in the earliest numbered package that needs it (e.g. 07 `p01_support`), never in the root.
- New package or moved class: add it to `tools/study-order/curriculum.py` (title, concept prerequisites, stage, checkpoint), then run the generator. It refuses to write while a rule is broken.
- `package-info.java` and `STUDY-ORDER.md`/`STUDY-ROADMAP.md` are generated: do not edit by hand.
- Enforced by `18-cicd` `PackageDagTest` (every `mvn test`) and the `generated-docs` CI job.
- Test-only packages outside the module root (`com.fintech.fixtures`, `com.fintech.eurekatest`, `configtest`, `gatewaytest`) stay unnumbered: they must stay outside component scanning.

## Pinned versions (root `pom.xml`)

Java 17 (`<release>17`, `-parameters` on) · Spring Boot 3.2.0 (BOM import, no Boot parent) · Spring Cloud 2023.0.0 · Flyway 10.4.1 · JJWT 0.12.3 · kafka-clients 3.6.1 (Kafka server test artifacts pinned to the same version) · Testcontainers 1.19.3 · Resilience4j 2.2.0 · Lombok 1.18.30

Pinned **before** the Boot BOM (first-declared wins for imported BOMs): Spring Framework 6.2.7 (BOM), Spring Security 6.5.0 (BOM), PostgreSQL 42.7.3, bcprov/bcpkix/bcutil 1.78.1, jettison 1.5.4, woodstox 6.6.2, FreeMarker 2.3.33.

Deviations from the original brief (forced by the Spring 6.2.7 pin):
- **springdoc 2.7.0 instead of 2.3.0.** springdoc < 2.7 calls `ControllerAdviceBean(Object)`, removed in Spring 6.2, so `/v3/api-docs` returns 500.
- **FreeMarker 2.3.33 added.** Eureka server pulls FreeMarker 2.3.32 and Spring 6.2 needs 2.3.33.
- **`-Ptestcontainers` sets `api.version=1.44`** for surefire. Testcontainers 1.19.3's docker-java default API version is rejected by Docker Engine 29+ (HTTP 400, minimum 1.40).
- **`@DynamicPropertySource` instead of `@ServiceConnection`** in module 17. Boot 3.2.0's connection-details factory lookup fails under Spring 6.2.7 ("No ConnectionDetailsFactory found").

## Rules for code in this repo

- Money is `BigDecimal` (or integer minor units); never `double`. Quote money in YAML (`"1000.00"`), unquoted it binds as `1000.0`.
- Constructor injection only, DTOs at the edges, no entities over HTTP.
- Atomic debit+credit, idempotent mutating operations, audit trail for money movement.
- No secrets in the repo: keys come from env vars; test keys/certs are test-only or generated at test time.
- Tests needing Docker are `@Tag("docker")`; gateway tests `@Tag("gateway")`. Module 07 runs every scenario on PostgreSQL too (`Postgres*Test` subclasses sharing one container via `PostgresSupport`). Both are excluded by default via surefire `excludedGroups` (profiles swap in a non-matching tag).

## Gotchas discovered while building (each is documented in the module README)

- **Self-invocation** skips `@Transactional`/`@Async`/`@Cacheable`; CGLIB proxies have uninitialised fields (module 04).
- Test `@Configuration` classes inside the scanned package get picked up by `@SpringBootTest` (module 04 moved them to `com.fintech.fixtures`).
- `ddl-auto=validate` catches `char(3)` vs `varchar` mismatches (05).
- H2 applies `LIMIT` before `SKIP LOCKED`; PostgreSQL after. Module 06 probes row-by-row on H2.
- Spring Data `save()` with an assigned id does `merge`, not `persist`, so a duplicate key silently becomes an UPDATE (07). `em.flush()` throws Hibernate's `ConstraintViolationException`, not Spring's (07 `DuplicateKeys`).
- Catch duplicate-key exceptions **outside** the `@Transactional` method, or the transaction ends with `UnexpectedRollbackException` (07).
- Boot 3.2 does not register a `CurrentTenantIdentifierResolver` bean with Hibernate; `@TenantId` does not filter `em.find()` (08).
- `AbstractRoutingDataSource` + `readOnly` needs `LazyConnectionDataSourceProxy` (08).
- `@Primary` beans hijack injection of a second template or factory; use `@Qualifier` (09).
- Resilience4j: put `fallbackMethod` only on the outermost annotation (12).
- Eureka server on the same classpath as clients needs a Jersey 3 transport bean in tests (13).
- `ExecutorService` is not `AutoCloseable` on Java 17 (15).
- `MockRestServiceServer` sees relative URIs when `rootUri` is used (17).
- Python vs Java rounding of `229.95`: use exact decimals (21).
- Without the Boot parent, `spring-boot-maven-plugin` has no `repackage` execution. `pluginManagement` only configures it; the parent also declares it in `<build><plugins>`, so every module jar is executable. Module 13 (two services) uses `layout=ZIP` + `-Dloader.main=...` to pick one.
- Fencing tokens must never go backwards: leader `resign()` expires the lease row instead of deleting it (11).
- Docker image: `docker build -f 16-docker-k8s/docker/Dockerfile .` from the repo root (`.dockerignore` excludes `target/`).
- Header/path-variable constraints raise `ConstraintViolationException` (or `HandlerMethodValidationException`), not `MethodArgumentNotValidException`: handle them or they become 500s (02).
- Hash-chain appends are a read-modify-write: lock the `audit_chain_head` row and keep `prev_hash` unique, or concurrent postings fork the chain (07).
- Idempotency reservations carry an owner token: stale ones are taken over, completion is fenced, release deletes only own IN_PROGRESS rows, so in-doubt commits replay instead of repeating (07).
- Live-coding `Bank`: reserve the transfer id before taking account locks; a re-check under the locks misses the same id on a different account pair (20).
- Name the Kafka DLT explicitly in `DeadLetterPublishingRecoverer`: newer Spring Kafka defaults to `<topic>-dlt` instead of `<topic>.DLT` (09).
- Renumbering packages: nested-type references inside JPQL strings (`com.fintech.testing.p01_domain.Payment$Status`) are not seen by the compiler; grep for `$` FQNs after moving entities (17).
- Spring Security 6 authorises the ERROR dispatch: permit `DispatcherType.ERROR`, or every error on a public endpoint (404, malformed JSON) reaches clients as 401. MockMvc never performs the error dispatch: test it on a real port (03 `ErrorDispatchTest`).
- Expected duplicates (idempotency keys, message ids) are a return value, not an exception: 07 `KeyClaims` uses `ON CONFLICT DO NOTHING` on PostgreSQL (H2 2.2 lacks it, so JDBC + 23505 there). Exception-driven duplicates cost a rollback and an ERROR log per retry.
- Only SQLSTATE 23505 is a duplicate. NOT NULL/FK/CHECK (23502/23503/23514) are real errors; treating them as duplicates silently drops messages (07 `DuplicateKeys`).
- Never load an unbounded table into one persistence context: 07 `verifyChain` pages by keyset and clears the context.
- Rate limiter: clamp negative elapsed time (clock steps back) and evict full buckets (11).
- Embedded Eureka server in tests: set `eureka.instance.hostname=localhost` or it replicates to a phantom `localhost:8761` peer (13).
- Spring Kafka logs every blocking retry ("Seek to current") at ERROR by default; `DefaultErrorHandler.setLogLevel(WARN)` (09).
- `21-system-design/README.md` is generated: edit `generate_designs.py`, never the README (CI fails on drift).
