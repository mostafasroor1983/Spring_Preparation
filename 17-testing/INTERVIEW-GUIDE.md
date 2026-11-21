# 17 Testing: Interview Guide

> The test pyramid in Spring Boot: pure unit tests, parameterised and property tests, Mockito, `@WebMvcTest`, `@DataJpaTest`, `@RestClientTest`, `@SpringBootTest` with `@MockBean`/`@SpyBean` fault injection, Testcontainers, context caching, deterministic time, and what to test in money code.
> Code: `com.fintech.testing` · Run: `mvn -q test -pl 17-testing` · Real PostgreSQL: `mvn test -Ptestcontainers -pl 17-testing`

---

## 1. The 60-second pitch

There are many fast tests at the bottom, fewer at each layer above, and real infrastructure only where semantics differ (SQL dialects, locking, constraints). **Failure injection happens at every layer**:

| Layer | Fault injected |
|---|---|
| Unit | PSP outage |
| HTTP client slice | Every PSP fault code |
| Integration | DB failure on save |
| Web slice | Invalid input |
| JPA slice and Postgres | Constraint violations |

Time is injected (`Clock`), randomness is controlled, and nothing sleeps. Money logic is tested with tables of edge cases and property checks.

---

## 2. Core concepts in depth

### 2.1 The pyramid in this module

| Layer | Test class | Tools | Loads | Speed |
|---|---|---|---|---|
| Pure unit | `FeeCalculatorTest` | `@ParameterizedTest` + `@CsvSource`, `@RepeatedTest` properties | Nothing | ms |
| Unit with mocks | `PaymentServiceUnitTest` | Mockito `@Mock`, `ArgumentCaptor`, `verifyNoInteractions`, fixed `Clock` | Nothing | ms |
| Web slice | `PaymentControllerSliceTest` | `@WebMvcTest` + `@MockBean` | The MVC layer | ~1 s |
| JPA slice | `PaymentRepositorySliceTest` | `@DataJpaTest`, `TestEntityManager`, real Flyway | JPA + DB | ~2 s |
| HTTP client slice | `PspClientRestClientTest` | `@RestClientTest` + `MockRestServiceServer` | The client + Jackson | ~1 s |
| Integration | `PaymentFlowIntegrationTest` | `@SpringBootTest`, `@MockBean` PSP, `@SpyBean` repository | The whole app | ~3 s |
| Real infrastructure | `PostgresContainerTest` (`@Tag("docker")`) | Testcontainers + `@DynamicPropertySource` | App + PostgreSQL | ~10 s |

### 2.2 Pure unit and property tests (`FeeCalculatorTest`)

```java
@ParameterizedTest
@CsvSource({ "10.00, 0.50", "100.00, 1.50", "10000.00, 25.00" })   // min fee, percentage, cap
void feeSchedule(BigDecimal amount, BigDecimal expectedFee) { ... }

@RepeatedTest(200) void propertiesHoldForRandomAmounts() {
   // fee ≥ min, fee ≤ cap, fee scale == 2, fee < amount   (invariants, seeded Random)
}
```

**Money edge cases to tabulate:**
- zero and negative amounts (rejected: `rejectsNonPositive`)
- the min and max fee boundaries
- rounding at .005
- scale
- currencies with 0 or 3 decimals
- huge values

### 2.3 Mockito unit tests (`PaymentServiceUnitTest`)

| Test | Technique |
|---|---|
| `authorizedPaymentIsAcceptedWithFeeAndSameDaySettlement` | `ArgumentCaptor` to inspect what was saved |
| `failureInjection_pspOutageYieldsPendingNeverAccepted` | `when(psp.authorize(..)).thenThrow(...)` returns PENDING |
| `dailyLimitRejectsWithoutCallingThePsp` | `verifyNoInteractions(psp)`: no external call on a business rejection |
| `idempotentReplayReturnsStoredPaymentAndDoesNothingElse` | `verify(repo, never()).save(any())` |
| `cutOffAndWeekendRollingUseTheInjectedClockAndLondonTime` | `Clock.fixed(...)` around 16:00 Europe/London, a Friday after cut-off rolling to Monday, and DST |

**Mocking rules:**
- Mock what you do not own *at the boundary* (PSP client, clock).
- Do not mock value objects or the class under test.
- Verify interactions only where they are the behaviour, such as "no PSP call".

### 2.4 Web slice (`@WebMvcTest`, `PaymentControllerSliceTest`)

- Loads only the controller, the advice, the MVC infrastructure and Jackson. Services are `@MockBean`s.
- `mapsRequestToCommandAndReturns201`: request mapping, status and JSON.
- `validationHappensBeforeTheServiceIsTouched`: a 400, and `verifyNoInteractions(service)`.

### 2.5 JPA slice (`@DataJpaTest`, `PaymentRepositorySliceTest`)

- Uses an embedded DB, **real Flyway migrations**, and JPA repositories. Each test runs in a rolled-back transaction.
- `totalSinceIgnoresRejectedAndOlderPayments` tests a custom aggregate query.
- `databaseConstraintsAreTheLastLineOfDefence` persists invalid data with `TestEntityManager`, then calls `flush()` and expects `ConstraintViolationException` / `DataIntegrityViolationException`. **Without `flush()`, nothing reaches the DB.**

### 2.6 HTTP client slice (`@RestClientTest`, `PspClientRestClientTest`)

```java
server.expect(requestTo("/authorize")).andExpect(method(POST))
      .andExpect(jsonPath("$.amount").value("100.00"))
      .andRespond(withSuccess(json, APPLICATION_JSON));
```

`failureInjection_eachPspFaultMapsToTheRightOutcome` covers:

| PSP response | Outcome |
|---|---|
| 402 | Declined |
| 503 | Unavailable (retryable) |
| 429 | Throttled |
| Timeout | Unavailable |

**Gotcha found while building:** with `rootUri` configured, `MockRestServiceServer` sees **relative** URIs. Expect `/authorize`, not the absolute URL.

### 2.7 Integration with fault injection (`PaymentFlowIntegrationTest`)

- `endToEndThroughRealTransactionAndDatabase`: controller → service → repository → H2. The PSP is mocked.
- `failureInjection_databaseFailureOnSavePropagatesAndLeavesNoRow`: `@SpyBean PaymentRepository` with `doThrow(new DataAccessResourceFailureException(..)).when(repo).save(any())`. The error propagates and no row is written.
- `@SpyBean` wraps the real bean, so only the stubbed methods change. It is ideal for injecting a single fault.

### 2.8 Testcontainers (`PostgresContainerTest`)

```java
@Container static PostgreSQLContainer<?> pg = new PostgreSQLContainer<>("postgres:16-alpine");
@DynamicPropertySource static void datasource(DynamicPropertyRegistry r) {
    r.add("spring.datasource.url", pg::getJdbcUrl); ...
}
```

- `flywayMigrationsAndQueriesWorkOnRealPostgres`.
- **`@DynamicPropertySource`, not `@ServiceConnection`.** Under Spring Framework 6.2.7 with Boot 3.2.0, `@ServiceConnection` fails ("No ConnectionDetailsFactory found"). With matching versions, `@ServiceConnection` is the shorter option.
- **Docker Engine 29+** rejects Testcontainers 1.19.3's default API version. The `testcontainers` profile sets `api.version=1.44`.
- **Speed:** singleton containers (a static field in a base class), `testcontainers.reuse.enable=true` locally, and Alpine images.

### 2.9 Spring test context caching

- Contexts are cached by their configuration key: classes, profiles, properties, the `@MockBean` set and initialisers.
- **Every distinct `@MockBean` / `@SpyBean` combination creates a new context.** Standardise base classes.
- `@DirtiesContext` throws the context away, which is expensive. Use it sparingly.
- Check reuse with the `org.springframework.test.context.cache` DEBUG logs.

---

## 3. Code map

| Production class | Tests |
|---|---|
| `FeeCalculator` | `FeeCalculatorTest` |
| `PaymentService` (limit, idempotency, cut-off, PSP outcome) | `PaymentServiceUnitTest`, `PaymentFlowIntegrationTest` |
| `PaymentController` | `PaymentControllerSliceTest` |
| `PaymentRepository`, `Payment` | `PaymentRepositorySliceTest`, `PostgresContainerTest` |
| `PspClient` | `PspClientRestClientTest` |

---

## 4. Pitfalls

1. **`@SpringBootTest` for everything.** Slow suites, so developers stop running them.
2. **`Thread.sleep` to wait for async work.** Flaky and slow. Use Awaitility or latches.
3. **`LocalDateTime.now()` in production code.** Untestable cut-offs. Inject `Clock`.
4. **`@Transactional` tests for service flows.** They hide commit-time behaviour, `REQUIRES_NEW` and `@TransactionalEventListener`.
5. **Only H2.** Dialect and locking differences slip into production (module 06).
6. **Over-mocking.** Tests mirror the implementation and break on every refactor.
7. **Asserting on log text or exact error messages** instead of behaviour and stable codes.
8. **Ignoring flaky tests.** Quarantine and fix them. Retries hide real races.

---

## 5. Interview Q&A

### Fundamentals

**Q1. Explain the test pyramid.**
Many fast, isolated unit tests at the base. Fewer integration and slice tests in the middle. Very few slow end-to-end tests at the top. The aim is fast feedback and pinpointed failures, with confidence from real integration where it matters.

**Q2. `@Mock` vs `@MockBean` vs `@SpyBean`?**
`@Mock` is a plain Mockito mock with no Spring context. `@MockBean` replaces or adds a bean in the Spring context with a mock. `@SpyBean` wraps the real bean in a spy, so you stub only selected methods. That is great for fault injection. (Spring 6.2 adds `@MockitoBean` / `@MockitoSpyBean` as successors.)

**Q3. What do `@WebMvcTest` and `@DataJpaTest` load?**
`@WebMvcTest` loads the MVC infrastructure, controllers, advice, converters, filters and Jackson. `@DataJpaTest` loads JPA, the repositories, the DataSource (embedded by default), Flyway or Liquibase, and a transactional test with rollback.

**Q4. Why inject a `Clock`?**
Time-dependent rules (cut-offs, expiry, interest, daily limits) become deterministic. Tests can freeze time at boundaries, weekends and DST transitions.

**Q5. What is Testcontainers?**
A library that starts real dependencies (PostgreSQL, Kafka, Redis) in Docker for tests, with lifecycle managed by JUnit. You get production-like semantics without shared test environments.

### Intermediate

**Q6. Why are Spring tests slow, and how do you speed them up?**
Context creation dominates. Causes are context churn (different mocks, properties or profiles, `@DirtiesContext`), full contexts where a slice would do, and container start-up. Fix them with consistent base classes, slices, singleton or reused containers, parallel execution where safe, and splitting slow suites into a separate CI job.

**Q7. Should tests use `@Transactional`?**
For repository slices, yes: automatic rollback. For service flows, usually no. It hides lazy-loading problems, commit-time constraint checks, `REQUIRES_NEW` semantics and after-commit listeners. Clean up explicitly instead.

**Q8. How do you test an HTTP client?**
Use `@RestClientTest` with `MockRestServiceServer` (or WireMock) to verify the request (path, headers, body) and to simulate every response class: 2xx, 4xx, 5xx, 429, timeouts and malformed bodies. Check the mapping to domain outcomes.

**Q9. What is property-based testing, and where does it help?**
You state invariants that must hold for all inputs and test them against many generated inputs (jqwik, or a seeded `@RepeatedTest`). For money: a fee is never negative and never above the amount, allocations sum to the total, and conversions round-trip within tolerance.

**Q10. How do you test asynchronous code?**
Use Awaitility (`await().atMost(5, SECONDS).until(...)`) instead of sleeps. Inject executors (synchronous in unit tests). Use latches for deterministic interleaving. For Kafka, use embedded or containerised brokers with consumer polling helpers.

### Senior

**Q11. Design a test strategy for a payments service.**
- **Unit:** fees, limits, state machines, rounding, as table-driven and property tests.
- **Slices:** controller validation and error mapping, repositories with real migrations, PSP client fault mapping.
- **Integration:** happy path plus fault injection (DB, PSP, broker).
- **Testcontainers** for dialect, locking, outbox and Kafka transactions.
- **Contract tests** with consumers and PSP stubs.
- **A few E2E smoke tests** in staging.
- **Non-functional:** load tests (k6, Gatling), chaos experiments, mutation testing (PIT) on money logic, and a coverage floor in CI (module 18).

**Q12. What is mutation testing, and why use it on fee logic?**
PIT mutates the bytecode (changes `>` to `>=`, removes calls, alters constants) and reruns the tests. Surviving mutants show assertions that do not pin the behaviour. Line coverage can be 100% with weak assertions. Mutation score reveals that, and boundary bugs are exactly what costs money.

**Q13. How do you keep integration tests reliable in CI?**
- Isolated data per test (unique ids, or truncation).
- No order dependence.
- Deterministic clocks and seeds.
- Container health waits.
- Generous but bounded timeouts.
- Retries only at the infrastructure-setup level.
- Track flaky tests and fix them within an SLA.

**Q14. How do you test a database migration?**
- Run Flyway on a real PostgreSQL in CI from an empty DB *and* from a production-like snapshot.
- Validate with `ddl-auto=validate`.
- Test the expand/contract compatibility: the old app version still works against the new schema.
- Time long migrations, and check locks (`lock_timeout`, `CREATE INDEX CONCURRENTLY`).

### Scenario

**Q15. A bug: payments after 16:00 on the last Friday of October settled on the wrong day.**
Write a failing test first, with `Clock.fixed` at that instant in Europe/London, which is the DST end weekend. Fix the cut-off logic: compare in the zone's local time, not UTC. Add table cases for both DST transitions and for weekends.

**Q16. The test suite takes 25 minutes, and developers skip it.**
1. Profile it: which classes create new contexts?
2. Merge the different `@MockBean` sets into shared base classes, and remove `@DirtiesContext`.
3. Turn full-context tests into slices.
4. Share singleton containers.
5. Parallelise modules.
6. Split the pipeline: a fast job on every push, Docker tests in a parallel job.

**Q17. A test passes alone but fails in the full suite.**
Shared state: static fields, a cached context polluted by a previous test, leftover DB rows, a stubbed `@SpyBean` not reset, system properties, time zone, or `Locale` defaults. Find the culprit by bisecting the test order, then isolate the state.

---

## 6. Hands-on drills

1. Add a jqwik property test: `allocate(total, n)` parts always sum to the total (see module 19 p01).
2. Add PIT to this module's POM and get the mutation score on `FeeCalculator` above 90%.
3. Rewrite `PostgresContainerTest` as a singleton container shared by two test classes.
4. Add a `@JsonTest` for `Payment` serialisation (`BigDecimal` scale preserved, no scientific notation).
