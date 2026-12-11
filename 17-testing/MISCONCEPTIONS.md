# 17 Testing: Misconceptions and Advanced Topics

> Unit tests, slices, mocks, transactions in tests, time, real infrastructure and money edge cases: what people assume, why it fails, a minimal fix, and the test that proves it.
> Companion docs: [README](README.md) · [INTERVIEW-GUIDE](INTERVIEW-GUIDE.md) · [STUDY-ORDER](STUDY-ORDER.md)

Each entry: **Myth**, then why it fails, a minimal example (wrong, then right), the rule, and the test that proves it.

---

## Misconceptions

### M1. "`@Transactional` on a test makes it cleaner, with no downside."

**Why it fails.** The test **never commits**, so it never hits commit-time behaviour:
- deferred constraint checks;
- version checks that run at flush;
- `@TransactionalEventListener(AFTER_COMMIT)`;
- `REQUIRES_NEW` interactions;
- lazy loading outside a transaction (the test keeps one open).

Bugs that appear only at commit pass silently.

```java
@SpringBootTest @Transactional class PaymentFlowTest { ... }   // Wrong for flow tests: hides commit-time bugs
// Right: real commits in flow tests, cleanup by unique data or truncation; @Transactional only in repository slices
entityManager.flush();                                        // and in slices, flush to reach the database
```

**Rule.** Use real transactions for flows. In `@DataJpaTest`, `flush()` before asserting on constraints.

**Proven by:** `PaymentRepositorySliceTest.databaseConstraintsAreTheLastLineOfDefence`, `PaymentFlowIntegrationTest.endToEndThroughRealTransactionAndDatabase`

### M2. "100% line coverage means the fee logic is tested."

**Why it fails.** Coverage counts lines that *ran*, not behaviour that was *checked*. A test that calls `fee(amount)` and asserts nothing covers 100%. Boundary bugs (`>` vs `>=` at the minimum fee) are invisible to coverage.

```java
@ParameterizedTest @CsvSource({ "10.00, 0.50", "100.00, 1.50", "10000.00, 25.00" })   // Right: table of boundaries
@RepeatedTest(200) void propertiesHoldForRandomAmounts() {                               // plus invariants
  // fee >= min, fee <= cap, fee < amount, scale == 2
}
```

**Rule.** Test boundaries with tables and invariants with properties. Use mutation testing (PIT) to check that the assertions bite.

**Proven by:** `FeeCalculatorTest.propertiesHoldForRandomAmounts`, `FeeCalculatorTest.rejectsNonPositive`

### M3. "Mocking everything makes unit tests robust."

**Why it fails.** Over-mocked tests mirror the implementation ("verify repo.save was called with X"), so every refactor breaks them while real bugs pass. Mocking value objects or the class under test tests nothing.

**Rule.**
- Mock only **boundaries you don't own**: the PSP client, the clock.
- Assert **outcomes** first.
- Verify an interaction only when the interaction *is* the behaviour, for example "on a limit breach, the PSP is never called".

**Proven by:** `PaymentServiceUnitTest.dailyLimitRejectsWithoutCallingThePsp`, `PaymentServiceUnitTest.failureInjection_pspOutageYieldsPendingNeverAccepted`

### M4. "Time-based logic is tested by running the test at the right time."

**Why it fails.** Cut-off at 16:00 London time, weekend rolling and DST transitions happen at specific instants. A test reading the real clock passes or fails depending on when CI runs.

```java
LocalDateTime.now()                                                            // Wrong: untestable
new PaymentService(..., Clock.fixed(Instant.parse("2026-10-30T16:00:01Z"), UTC))   // Right: pin the instant
```

**Rule.** Inject `Clock`. Tabulate the boundaries: one second before and after the cut-off, Friday night, both DST changes.

**Proven by:** `PaymentServiceUnitTest.cutOffAndWeekendRollingUseTheInjectedClockAndLondonTime`

### M5. "H2 in PostgreSQL mode is close enough to PostgreSQL."

**Why it fails.** Syntax, locking and error codes differ. This repo found several cases:
- `LIMIT` with `SKIP LOCKED` (module 06);
- no `ON CONFLICT` (module 07);
- different duplicate-key behaviour.

**Rule.** Run SQL-dialect and concurrency tests on the production engine with Testcontainers. Keep H2 for fast feedback.

**Proven by:** `PostgresContainerTest.flywayMigrationsAndQueriesWorkOnRealPostgres`

### M6. "MockMvc tests prove the HTTP behaviour end to end."

**Why it fails.** MockMvc runs the dispatcher in memory. There is **no servlet container**, so no error dispatch to `/error`, no real filter ordering from the container, and no TLS. Module 03 shipped a bug that only a real port revealed: public errors returned 401.

**Rule.** Use slices for the bulk. Add a few `RANDOM_PORT` tests for container behaviour (error pages, security on error dispatch, TLS).

**Proven by:** `PaymentControllerSliceTest.validationHappensBeforeTheServiceIsTouched`, `PaymentControllerSliceTest.mapsRequestToCommandAndReturns201`

### M7. "Testing failures needs a broken environment."

**Why it fails.** Waiting for the database or the PSP to fail in CI is luck. Faults can be injected deterministically at every layer instead.

```java
@SpyBean PaymentRepository repo;                                      // the real bean, one method stubbed
doThrow(new DataAccessResourceFailureException("db down")).when(repo).save(any());

server.expect(requestTo("/authorize")).andRespond(withStatus(SERVICE_UNAVAILABLE));   // HTTP client faults
```

**Rule.** Every external interaction gets at least one failure-injection test, named `failureInjection_*`.

**Proven by:** `PaymentFlowIntegrationTest.failureInjection_databaseFailureOnSavePropagatesAndLeavesNoRow`, `PspClientRestClientTest.failureInjection_eachPspFaultMapsToTheRightOutcome`

---

## Advanced topics made clear

### A1. What makes Spring tests slow: context churn

Spring caches application contexts by their configuration: classes, profiles, properties and the **set of `@MockBean`/`@SpyBean`**. Each distinct combination starts a new context, often 2–5 s each. Standardise base classes, avoid `@DirtiesContext`, and prefer slices.

### A2. The pyramid, with the cheapest tool for each question

| Question | Tool |
|---|---|
| Is the fee right? | Plain JUnit table or property test (ms) |
| Does the service orchestrate correctly? | Mockito at the boundaries, fixed `Clock` |
| Status codes, JSON, validation? | `@WebMvcTest` |
| Does my query and constraint work? | `@DataJpaTest` + `flush()`, then Testcontainers |
| Does the HTTP client map every PSP response? | `@RestClientTest` + `MockRestServiceServer` |
| Does it all commit together? | `@SpringBootTest` with real transactions |

**Proven by:** `PspClientRestClientTest.sendsTheRightRequestAndMapsApproval`, `PaymentRepositorySliceTest.totalSinceIgnoresRejectedAndOlderPayments`

### A3. Deterministic concurrency tests

Replace `sleep` with latches and barriers that *force* the interleaving: "T1 has read" → "T2 reads" → "T1 writes". Assert invariants (money conserved, exactly one effect), not timings. The repo removed four sleep-based races this way (modules 06, 12, 15 and 16).

---

## Takeaway

1. Commit in flow tests. Flush in slices.
2. Use tables and properties for money logic. Coverage is a floor, mutation testing is the check.
3. Mock boundaries only, and assert outcomes.
4. Inject the clock, and test on the real engine.
5. Inject failures deliberately at every layer.
