# Interview cheat sheet: 2-hour Q&A run-through

Read top to bottom in about two hours. Each block has a timebox, crisp answers, and the module where the answer is proven by a test. Say the answer, then the trade-off, then a production example.

| Block | Minutes | Modules |
|---|---|---|
| 1. Spring Boot and Spring internals | 0:00-0:20 | 01, 02, 03, 04 |
| 2. Databases and transactions | 0:20-0:45 | 05, 06, 07, 08 |
| 3. Distributed systems | 0:45-1:10 | 09, 10, 11, 12 |
| 4. Microservices, observability, concurrency | 1:10-1:35 | 13, 14, 15 |
| 5. Platform, testing, delivery | 1:35-1:45 | 16, 17, 18 |
| 6. Fintech problems and system design | 1:45-2:00 | 19, 20, 21 |

---

## 1. Spring Boot and internals (20 min)

**How does auto-configuration work?** `@EnableAutoConfiguration` imports candidates from `META-INF/spring/...AutoConfiguration.imports` via a *deferred* import selector, so they are processed after user config; `@Conditional*` decides. `@ConditionalOnMissingBean` lets user beans win. *(01)*

**Profiles vs properties?** Profiles select environments; properties toggle features. Validate config with `@Validated @ConfigurationProperties` so bad config fails startup. *(01)*

**Bean lifecycle order?** constructor -> injection -> `*Aware` -> `@PostConstruct` -> `afterPropertiesSet` -> init-method -> BPP after-init (proxies created here) ... `@PreDestroy` -> `destroy` -> destroy-method. Prototypes are never destroyed by the container. *(04 Q1-Q7)*

**Why doesn't `@Transactional` work when I call the method from the same class?** Self-invocation bypasses the proxy. Move it to another bean, inject a self-proxy, or use `TransactionTemplate`. *(04 Q11, Q25)*

**JDK proxy vs CGLIB?** JDK = interface-based; CGLIB = subclass (Boot default). Final/private methods are never advised. *(04 Q12-Q13)*

**Which exceptions roll back?** Unchecked and `Error`; checked exceptions commit unless `rollbackFor`. *(04 Q20-Q21)*

**`UnexpectedRollbackException`?** An inner `REQUIRED` method failed and marked the shared transaction rollback-only; the outer caught the exception and tried to commit. *(04 Q22)*

**`REQUIRES_NEW` vs `NESTED`?** New physical transaction plus a second connection (the outer is suspended) vs a savepoint on the same connection. *(04 Q23-Q24, 06)*

**`@TransactionalEventListener`?** Runs after commit (by default), so it is safe to publish to Kafka or send email only if the data committed. *(04 Q29)*

**REST errors?** RFC 7807 `ProblemDetail` with stable `type` URIs. 400 validation, 401/403 auth, 404, 409 conflict, 422 business rule, 429 rate limit, 5xx without internals plus a correlation id. *(02)*

**Idempotent POST?** `Idempotency-Key` header; same key + same body returns the stored response; same key + different body returns 422. *(02, 07)*

**JWT pitfalls?** Short TTL, verify `iss`/`aud`/`exp`, never `alg:none`, RS256 + JWKS across services, revoke via `jti` denylist. 401 = unauthenticated, 403 = forbidden. *(03)*

**mTLS?** Mutual certificate authentication; the CN/SAN maps to a principal; the container rejects unknown CAs before your code runs. *(03 MtlsTest)*

## 2. Databases and transactions (25 min)

**Optimistic vs pessimistic locking?** `@Version` with conditional UPDATE and retry on conflict (low contention) vs `SELECT ... FOR UPDATE` (hot rows, short critical sections, lock ordering). *(05, 06)*

**Lost update fixes?** `FOR UPDATE`, atomic SQL `SET balance = balance + ?`, or `@Version`. *(06 lostUpdate...)*

**Isolation levels in PostgreSQL?** RC (default, per-statement snapshot), RR (transaction snapshot, serialization errors on conflicting writes), SERIALIZABLE (SSI, retry on 40001). *(06)*

**SKIP LOCKED?** A DB-backed work queue where concurrent workers claim disjoint rows. PostgreSQL applies LIMIT after skipping; H2 does not. *(06)*

**N+1?** Lazy collection access per parent. Fix with fetch join, `@EntityGraph`, batch size or projections; detect it by counting statements in tests. *(06)*

**Deadlocks?** Inconsistent lock order. The DB kills a victim; fix with a global order (by id), short transactions and retries on 40P01. *(06, 15)*

**HikariCP sizing?** Small pool (cores x 2 on the DB side), short `connection-timeout`. `REQUIRES_NEW` needs pool >= threads x depth or the pool self-deadlocks. *(06 PoolSelfDeadlockTest)*

**Double-entry?** Every journal balances (debits = credits); accounts have a normal side; the postings are the truth and balances are a cache; corrections are reversals. *(07)*

**Idempotency-key protocol?** Reserve the key in its own tx; run the effect and complete the key in one tx; release the key on failure. Use `persist`, not `save`, for assigned ids. *(07)*

**Exactly-once?** At-least-once delivery plus an idempotent effect (processed-message id in the same tx as the effect). *(07, 10)*

**2PC vs saga?** 2PC is atomic but blocking (coordinator crash leaves locks held). A saga uses local commits plus compensations and is eventually consistent. *(07)*

**Audit trail?** Append-only, hash-chained rows in the same transaction as the business change (MANDATORY propagation). *(07)*

**Reconciliation?** Journal balanced, cached balance = sum of postings, trial balance = 0, and external statements matched. *(07, 19 P09)*

**CQRS / event sourcing?** Events are the source of truth; the stream version is the optimistic lock; snapshots bound replay; projections are eventually consistent. *(08)*

**Read replicas?** Route `readOnly` to replicas (needs `LazyConnectionDataSourceProxy`), guard read-your-writes, degrade to primary. *(08)*

**Sharding?** Choose a key that keeps transactions local (customer). Hash-mod resharding moves ~80 % of keys; consistent hashing moves ~1/N. *(08, 11)*

**Multi-tenancy?** Discriminator (`@TenantId`), schema per tenant, or DB per tenant. Fail closed without a tenant. `em.find()` is not filtered. *(08)*

**Caching money?** Never cache balances you make decisions on. Cache reference data with a TTL, `sync=true` against stampedes, and `@CachePut` for write-through. *(08)*

## 3. Distributed systems (25 min)

**Kafka ordering?** Only within a partition; key by aggregate (account). Concurrency = partitions. *(09)*

**No message loss?** `acks=all`, idempotence, `min.insync.replicas=2`, commit offsets after processing, idempotent consumers. *(09)*

**Retries and DLT?** Blocking retries for transient errors; poison pills skip retries and go to `.DLT` with diagnostic headers; replay after the fix. *(09)*

**Kafka transactions?** Atomic multi-topic writes visible only to `read_committed` consumers; Kafka-to-Kafka only. *(09)*

**Dual-write problem?** DB + broker are two systems. The outbox writes the event in the DB transaction; a relay/CDC publishes at least once; an inbox deduplicates. *(10)*

**Orchestration vs choreography?** Central coordinator with persisted state (clear, resumable) vs event reactions (decoupled, implicit flow). Compensations must be idempotent. *(10)*

**Distributed lock safety?** TTL locks do not give mutual exclusion under pauses; use fencing tokens checked by the resource. Redis locks are for efficiency, not correctness. *(11)*

**Leader election?** Lease plus heartbeat plus a monotonic fence; the old leader is fenced out after takeover. *(11)*

**ShedLock?** At most once per interval across instances; it is not a general lock. *(11)*

**Rate limiting?** Token bucket (burst + steady rate), atomic Lua in Redis for a cluster, 429 + `Retry-After`. *(11)*

**Resilience order?** Timeouts everywhere, then retries (idempotent + jitter + cap), circuit breaker, bulkhead, load shedding, honest fallbacks. *(12)*

**Why jitter?** It de-synchronises retry storms. *(12)*

**Fallback gotcha?** Put the fallback on the outermost annotation only; an inner fallback hides failures from Retry/CircuitBreaker. *(12)*

**Payment fallbacks?** PENDING plus reconciliation, never approve-on-failure; never retry a decline. *(12)*

## 4. Microservices, observability, concurrency (25 min)

**Discovery + Feign?** Logical name -> LoadBalancer -> DiscoveryClient (Eureka/K8s) -> instance. Always set Feign timeouts (the default read timeout is 60 s). *(13)*

**Gateway vs BFF?** Gateway = cross-cutting edge (auth, rate limit, routing). BFF = per-client aggregation, parallel fan-out and graceful degradation. *(13)*

**Strangler fig?** Facade, then migrate per capability with config-driven sticky rollout, with an ACL translating the legacy model. *(13)*

**Contract tests?** Consumer-written contracts verified by the provider build and stubbed for the consumer build; they catch interface drift early. *(13)*

**Config server?** Externalised, versioned config imported at startup. Quote money in YAML. *(13)*

**Observation API?** One instrumentation point yields a timer, a span and MDC entries. Low-cardinality tags on metrics; ids only on spans. *(14)*

**Trace propagation?** W3C `traceparent`; build `RestClient` from the auto-configured builder. *(14)*

**Correlation id vs trace id?** The correlation id is customer-quotable and stable; the trace id can be sampled away. Validate incoming ids to stop log injection. *(14)*

**SLO alerting?** Burn rate with multi-window (1 h + 5 m at 14.4x pages; 6 h + 30 m at 6x pages). Short windows make alerts reset quickly. *(14)*

**CompletableFuture rules?** Dedicated executor, a deadline on every future, per-call `exceptionally`, bounded queues with backpressure. *(15)*

**Virtual threads?** Cheap blocking threads; do not pool them; limit downstream concurrency with semaphores; avoid pinning in `synchronized` (pre-JDK 24). Requires Java 21. *(15)*

**Check-then-act?** Not atomic even on `ConcurrentHashMap`; use `compute`/`merge`. *(15)*

**Deadlock-free transfer?** Lock in a global order or use tryLock with backoff; detect with `ThreadMXBean`; verify money conservation. *(15, 20)*

## 5. Platform, testing, delivery (10 min)

**Liveness vs readiness?** Liveness = restart me (internal state only). Readiness = route to me (include dependencies). Never put the DB in liveness. *(16)*

**Graceful shutdown?** `preStop` sleep, then SIGTERM, then Spring refuses traffic and finishes in-flight work, then SIGKILL at the grace period. preStop + shutdown phase <= grace period. *(16)*

**HPA maths?** `ceil(current x metric/target)`, 10 % tolerance, clamped to min/max, scale-down stabilised. *(16)*

**Test pyramid?** Pure unit, Mockito, slices (`@WebMvcTest`, `@DataJpaTest`, `@RestClientTest`), integration with `@SpyBean` faults, Testcontainers. Inject a `Clock`. *(17)*

**`@Transactional` tests?** Fine for repository slices; they hide commit-time behaviour in flow tests. *(17)*

**CI/CD?** Fast tests first, Docker tests separately, coverage gate, image scan, OIDC, immutable images promoted, canary with automated rollback. *(18)*

## 6. Fintech problems and system design (15 min)

**Allocation?** Largest remainder in minor units; the sum is always exact. *(19 P01)*

**FX?** Customer-unfavourable side, no intermediate rounding, round trip must lose. *(19 P02)*

**Webhooks?** HMAC over timestamp.payload, constant-time compare, tolerance window, event-id dedup. *(19 P03)*

**Interest / amortisation?** Day-count conventions; round once; the final payment absorbs drift. *(19 P04-P05)*

**Velocity / duplicates / reconciliation / netting / arbitrage / order book / IDs?** See 19 P08-P20; each README has the approach, complexity, edge cases and follow-ups.

**Live coding?** LRU (map + list), hit counter (circular buckets), streams (`groupingBy` + `reducing` on BigDecimal), transfer (validation, ordering, idempotency, journal). *(20)*

**System design?** Use RESHADED: Requirements, Estimation (TPS, storage, Little's law), Storage, High-level, APIs, Detailed (hard parts), Evaluation, Distinctive component. *(21)*

**The five sentences that win fintech design rounds:**
1. "Every mutating API takes an idempotency key."
2. "Money moves only as balanced double-entry journals, and every change is audited."
3. "A timeout is an unknown outcome; we resolve it by inquiry and reconciliation, never by guessing."
4. "The money path is CP; read models and notifications are eventually consistent via an outbox."
5. "Reconciliation and control totals are designed in, with alerts on breaks."
