# 17 Testing: unit, slices, Testcontainers, failure injection

**Package:** `com.fintech.testing` · **Run:** `mvn -q test -pl 17-testing` · Real Postgres: `mvn test -pl 17-testing -Ptestcontainers`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

## The pyramid in this module

| Layer | Test | Tooling | Speed |
|---|---|---|---|
| Pure unit | `FeeCalculatorTest` | JUnit 5 `@ParameterizedTest`/`@CsvSource`, `@RepeatedTest` property checks | ms |
| Unit with mocks | `PaymentServiceUnitTest` | Mockito (`@Mock`, `ArgumentCaptor`, `verifyNoInteractions`), fixed `Clock` | ms |
| Web slice | `PaymentControllerSliceTest` | `@WebMvcTest` + `@MockBean` | ~1 s |
| JPA slice | `PaymentRepositorySliceTest` | `@DataJpaTest` + `TestEntityManager`, real Flyway migrations | ~2 s |
| HTTP client slice | `PspClientRestClientTest` | `@RestClientTest` + `MockRestServiceServer` (402, 503, 429, timeout) | ~1 s |
| Integration | `PaymentFlowIntegrationTest` | `@SpringBootTest`, `@MockBean` PSP, `@SpyBean` repository fault | ~3 s |
| Real infrastructure | `PostgresContainerTest` (`@Tag("docker")`) | Testcontainers + `@DynamicPropertySource` (see note) | ~10 s |

Failure injection appears at every layer: PSP outage (unit), every PSP fault code (client slice), DB failure on save (integration), invalid input (web slice), constraint violation (JPA slice and Postgres).

**Note on `@ServiceConnection`:** with Spring Framework 6.2.7 pinned under Boot 3.2.0 it fails with "No ConnectionDetailsFactory found", so this module uses `@DynamicPropertySource`. With matching Boot/Framework versions, `@ServiceConnection` is the shorter way.

## Principles

- **Test behaviour, not implementation**: assert outcomes and interactions that matter (no PSP call on limit breach), not private methods.
- **Determinism**: inject `Clock`, seed randomness, no `Thread.sleep` to wait for async work (use Awaitility), no shared mutable state between tests.
- **Slices over full contexts**: `@WebMvcTest`, `@DataJpaTest`, `@JsonTest`, `@RestClientTest` load a fraction of the app. Keep `@MockBean` sets consistent to reuse the cached context (each distinct set creates a new context).
- **Real dependencies where semantics matter**: SQL dialect, locking, JSONB, constraints, Kafka transactions => Testcontainers. Use singleton containers or Testcontainers' reuse to amortise start-up.
- **Money edge cases** belong in tables: minimum/maximum fee, rounding boundaries, scale, zero, negative, currency with 0/3 decimals, DST transitions for cut-offs.

## Interview Q&A

**Q: `@Mock` vs `@MockBean` vs `@SpyBean`?** `@Mock` is plain Mockito (no Spring). `@MockBean` replaces a bean in the Spring context. `@SpyBean` wraps the real bean so you can stub selected methods, ideal for fault injection.

**Q: Why are my Spring tests slow?** Context churn: different `@MockBean`s, `@DirtiesContext`, profiles or properties create new contexts. Standardise base test classes, prefer slices, and check the context-cache hit rate.

**Q: Should tests be `@Transactional`?** Convenient rollback, but it hides bugs: lazy-loading outside transactions, `REQUIRES_NEW` behaviour, commit-time constraint checks, `@TransactionalEventListener`s never fire. Use it for repository slices; avoid it for service/flow tests.

**Q: H2 vs Testcontainers?** H2 is fast but not PostgreSQL: different SQL, locking, isolation and error codes. Use H2 for quick feedback and Testcontainers in CI for anything dialect- or concurrency-sensitive (module 06 runs both).

**Q: How do you test time-dependent logic?** Inject `java.time.Clock`; test boundaries (15:59:59 vs 16:00:00), weekends, DST changes and time zones explicitly.

**Q: Mutation testing?** PIT changes the code (e.g. `>` to `>=`) and checks that a test fails. It finds untested boundaries that line coverage misses: valuable for fee and limit logic.
