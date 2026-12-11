# Module interview guides

Every module has an `INTERVIEW-GUIDE.md` next to its `README.md`. The README is the quick reference. The guide is the deep dive, with these sections:

1. **The 60-second pitch:** what to say first.
2. **Core concepts in depth:** each one tied to the classes and tests that demonstrate it.
3. **Code map:** where every concept lives, and which test proves it.
4. **Pitfalls:** the mistakes interviewers probe for.
5. **Interview Q&A:** graded Fundamentals → Intermediate → Senior → Scenario.
6. **Hands-on drills:** small changes to make against the real tests.

Packages inside every module are numbered in dependency order (`p01_…`, `p02_…`); [STUDY-ROADMAP.md](STUDY-ROADMAP.md) explains the convention, and each module's `STUDY-ORDER.md` gives the package graph, stages and checkpoints.

Each module also has a `MISCONCEPTIONS.md`: the wrong mental models engineers bring to that topic, why each fails, a minimal wrong-versus-right example, the rule that resolves it, and the test in the module that proves it (citations are checked by `tools/study-order/generate.py --check`). Read it after the guide, before the drills.

Suggested order: 01–05 (Spring core), 06–08 (data), 09–11 (distributed), 12–16 (production), 17–18 (delivery), then 19–21 (coding and design rounds). For a 2-hour cram, use [INTERVIEW-CHEATSHEET.md](INTERVIEW-CHEATSHEET.md).

| # | Guide | Covers | Questions answered |
|---|---|---|---|
| 01 | [01 Boot Foundations](01-boot-foundations/INTERVIEW-GUIDE.md) | Auto-configuration, conditions, profiles, externalised configuration, validated `@ConfigurationProperties`, and why constructor injection matters. | 20 |
| 02 | [02 REST API](02-rest-api/INTERVIEW-GUIDE.md) | HTTP semantics, Bean Validation, RFC 7807 `ProblemDetail` errors, OpenAPI (springdoc 2.7.0), idempotent `POST`, and MockMvc testing. | 20 |
| 03 | [03 Security](03-security/INTERVIEW-GUIDE.md) | Spring Security filter chains, JWT (JJWT 0.12), RBAC and method security, OAuth2 resource server, mTLS with a real TLS handshake, password storage. | 19 |
| 04 | [04 Spring Internals](04-spring-internals/INTERVIEW-GUIDE.md) | The container, bean lifecycle, post-processors, scopes, proxies and AOP, `@Async`, `@Cacheable`, and `@Transactional` propagation, rollback and events. Every concept is backed by a test named after the interview question. | 19 |
| 05 | [05 JPA Ledger](05-jpa-ledger/INTERVIEW-GUIDE.md) | JPA and Hibernate fundamentals, the persistence context, Flyway migrations, `ddl-auto=validate`, optimistic and pessimistic locking, an immutable append-only ledger, and money in the database. | 19 |
| 06 | [06 Database Deep Dive](06-db-deep-dive/INTERVIEW-GUIDE.md) | HikariCP sizing and exhaustion, transaction propagation cost, isolation levels and anomalies, lost updates, optimistic vs pessimistic locking, `SKIP LOCKED` work queues, N+1, deadlocks, and chaos testing of the datasource. | 18 |
| 07 | [07 Transaction Integrity](07-transaction-integrity/INTERVIEW-GUIDE.md) | Double-entry bookkeeping, atomic multi-leg journals, idempotency keys, hash-chained audit trails, reconciliation, 2PC vs sagas, and exactly-once *effects*. | 19 |
| 08 | [08 Data Scaling](08-data-scaling/INTERVIEW-GUIDE.md) | Event sourcing, CQRS, sharding and resharding, read replicas with read-your-writes, multi-tenancy with Hibernate `@TenantId`, and caching with Caffeine (`@Cacheable(sync=true)`, TTL, write-through). | 18 |
| 09 | [09 Kafka](09-kafka/INTERVIEW-GUIDE.md) | Partitions and ordering, consumer groups and rebalances, idempotent producers, delivery semantics, blocking retries, dead-letter topics, Kafka transactions and `read_committed`, embedded KRaft vs Testcontainers. | 18 |
| 10 | [10 Outbox, Inbox and Sagas](10-outbox-saga/INTERVIEW-GUIDE.md) | The dual-write problem, the transactional outbox, polling relay vs CDC (Debezium), inbox de-duplication, orchestrated and choreographed sagas, compensation, and crash recovery. | 17 |
| 11 | [11 Distributed Coordination](11-coordination/INTERVIEW-GUIDE.md) | Distributed locks and their limits, fencing tokens, Redis Lua scripts, lease-based leader election, ShedLock for scheduled jobs, consistent hashing with virtual nodes, and token-bucket rate limiting (local and Redis). | 17 |
| 12 | [12 Resilience](12-resilience/INTERVIEW-GUIDE.md) | Timeouts, retries with exponential backoff and jitter, circuit breakers (count-based and slow-call), bulkheads, time limiters, load shedding with priorities, honest fallbacks, and Resilience4j aspect ordering. | 17 |
| 13 | [13 Microservice Patterns](13-microservice-patterns/INTERVIEW-GUIDE.md) | Service discovery (Eureka), declarative HTTP clients (OpenFeign) with client-side load balancing, API gateway (Spring Cloud Gateway MVC), Backend-for-Frontend, Config Server, strangler fig migration, sidecar/ambassador, anti-corruption layer, and consumer-driven contract tests. | 17 |
| 14 | [14 Observability](14-observability/INTERVIEW-GUIDE.md) | Micrometer Observation API, business metrics, Prometheus with SLO histogram buckets, OpenTelemetry tracing over W3C `traceparent`, correlation ids and MDC, log correlation, SLIs and SLOs, error budgets, and multi-window multi-burn-rate alerting. | 17 |
| 15 | [15 Concurrency](15-concurrency/INTERVIEW-GUIDE.md) | The Java Memory Model, thread-safety (races, check-then-act, atomics, `ConcurrentHashMap.compute/merge`, immutability), executors and backpressure, `CompletableFuture` composition (timeouts, hedging, fan-out), virtual threads, and deadlock-safe money transfers. | 17 |
| 16 | [16 Docker and Kubernetes](16-docker-k8s/INTERVIEW-GUIDE.md) | Multi-stage layered images, JVM in containers, Spring Boot probes (startup, liveness, readiness) and health groups, graceful shutdown, Kubernetes Deployments, resources, security context, HPA maths, PDBs, and manifest linting as tests. | 17 |
| 17 | [17 Testing](17-testing/INTERVIEW-GUIDE.md) | The test pyramid in Spring Boot: pure unit tests, parameterised and property tests, Mockito, `@WebMvcTest`, `@DataJpaTest`, `@RestClientTest`, `@SpringBootTest` with `@MockBean`/`@SpyBean` fault injection, Testcontainers, context caching, deterministic time, and what to test in money code. | 17 |
| 18 | [18 CI/CD](18-cicd/INTERVIEW-GUIDE.md) | GitHub Actions pipeline design (matrix, caching, job split, security gates, OIDC, environments), JaCoCo coverage gates, semantic versioning from conventional commits, automated canary analysis, and progressive delivery in regulated environments. | 17 |
| 19 | [19 Fintech Coding Problems](19-fintech-problems/INTERVIEW-GUIDE.md) | Twenty whiteboard and pair-programming problems drawn from real payment systems. Each one has code, tests and its own README in `problems/NN-*/README.md`. This guide adds what an interviewer will probe: the clarifying questions to ask, the key insight, complexity, and **follow-up questions with answers**. | 58 |
| 20 | [20 Live Coding](20-live-coding/INTERVIEW-GUIDE.md) | Four classic timed live-coding tasks: an LRU cache, a sliding-window hit counter, Java Streams over transactions, and a thread-safe bank transfer. Each comes with a talk track, the expected solution shape, edge cases, and follow-up questions with answers. | 21 |
| 21 | [21 System Design](21-system-design/INTERVIEW-GUIDE.md) | Ten fintech system designs in RESHADED format (Requirements, Estimation, Storage, High-level, APIs, Detailed, Evaluation, Distinctive component), with SVG diagrams, a tested capacity estimator, and the reflexes interviewers expect in money systems. | 15 |

Total: 417 interview and follow-up questions with answers across 21 guides.
