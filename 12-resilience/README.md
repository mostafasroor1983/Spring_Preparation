# 12 Resilience: timeouts, retry with backoff + jitter, bulkhead, circuit breaker, load shedding

**Package:** `com.fintech.resilience` · **Run:** `mvn -q test -pl 12-resilience`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

| Pattern | Code | Test |
|---|---|---|
| Timeouts | `HttpTimeoutTest` (`RestClient` connect/read), `TimeLimiter` | slow server cut at 300 ms; blackholed connect fails fast |
| Retry + backoff + jitter | `RetryConfig` / `IntervalFunction.ofExponentialRandomBackoff`, yaml `resilience4j.retry.instances.psp` | retry only transient errors, max attempts, jitter spreads clients |
| Circuit breaker | `CircuitBreakerConfig` COUNT_BASED window, half-open probes, yaml instance | OPEN -> fast fail -> HALF_OPEN -> CLOSED |
| Bulkhead | `Bulkhead` semaphore (max 2, no wait) | third concurrent call rejected immediately |
| Load shedding | `p02_shedding/LoadShedder`, `LoadSheddingFilter` (503 + Retry-After) | low priority shed first, high still admitted, no queueing |
| Composition | `p01_psp/ResilientPaymentService` with `@Retry`, `@CircuitBreaker`, `@TimeLimiter` + fallbacks | outage -> PENDING, decline -> never retried, slow -> timeout |

## Order of defence (outside-in)

1. **Timeouts everywhere** (connect, read, per-call budget). A missing timeout is an unbounded queue in disguise.
2. **Retries** only for idempotent operations and transient errors, with exponential backoff **and jitter**, capped attempts, and a total retry budget (e.g. max 10 % extra load). Retrying a declined card or a 400 is a bug; retrying a POST without an idempotency key double-charges.
3. **Circuit breaker** to stop hammering a dependency that is down, fail fast, and probe for recovery. Breaker per dependency (not per endpoint-method unless failure modes differ).
4. **Bulkheads** so one slow dependency cannot consume all threads/connections: separate pools or semaphores per dependency.
5. **Load shedding / admission control** at the edge: reject early (503/429) instead of letting queues grow; protect high-priority traffic.
6. **Fallbacks** that are *honest*: queue for later (PENDING), serve cached data with a staleness flag, or degrade features; never pretend success.

Resilience4j aspect order (outermost first): Retry > CircuitBreaker > RateLimiter > TimeLimiter > Bulkhead. A timeout therefore counts as a breaker failure and may be retried. Change with `resilience4j.*.*Aspect-order` if needed.

**Gotcha found while testing:** put `fallbackMethod` only on the outermost annotation. With `@Retry(fallbackMethod=...)` and `@CircuitBreaker(fallbackMethod=...)` on the same method, the inner breaker fallback turns the failure into a return value, so Retry never retries and the breaker's outer callers never see an error.

## Trade-offs

| Setting | Too low | Too high |
|---|---|---|
| Read timeout | False failures under normal p99 | Thread starvation during incidents. Rule: slightly above dependency p99, below your own SLO budget |
| Max attempts | Transient blips surface to users | Retry storms amplify outages (3 attempts x 3 layers = 27x load) |
| Breaker threshold | Flapping on noise | Opens too late; use `slowCallRateThreshold` too |
| Bulkhead size | Rejecting healthy traffic | No isolation; size from Little's law: concurrency = throughput x latency |
| Shed limit | Idle capacity wasted | Collapse under overload; prefer adaptive limits |

## Interview Q&A

**Q: Why jitter?** Without it, all clients that failed at the same instant retry at the same instant (synchronised retry storm). Random jitter decorrelates them (AWS "full jitter" / "decorrelated jitter").

**Q: Retry at which layer?** Once, at the layer that knows the operation is idempotent. Avoid stacked retries (client + gateway + service + driver).

**Q: Circuit breaker vs retry?** Retry handles a single failed call; the breaker handles a failing *dependency* by remembering recent outcomes and refusing calls while it is unhealthy.

**Q: What is a slow-call breaker?** Resilience4j can open on `slowCallRateThreshold` (calls slower than `slowCallDurationThreshold`), catching brown-outs that never produce errors.

**Q: Thread-pool vs semaphore bulkhead?** Thread-pool isolates with its own threads (needed to enforce timeouts on blocking I/O, adds hand-off cost); semaphore limits concurrency on the caller's thread (cheap, no timeout enforcement by itself).

**Q: How do you test resilience?** Unit-test the state machines (here), fault injection in integration tests (slow/failing fakes, Toxiproxy, Chaos Mesh), game days in staging, and watch the metrics: `resilience4j_circuitbreaker_state`, retry counts, shed counts, p99 latency.

**Q: How do fallbacks interact with money?** Only "safe" fallbacks: mark PENDING and reconcile later, never approve on failure. A decline must stay a decline (ignored exception), not be retried or converted into PENDING.
