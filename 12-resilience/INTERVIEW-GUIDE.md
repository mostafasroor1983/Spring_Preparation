# 12 Resilience: Interview Guide

> Timeouts, retries with exponential backoff and jitter, circuit breakers (count-based and slow-call), bulkheads, time limiters, load shedding with priorities, honest fallbacks, and Resilience4j aspect ordering.
> Code: `com.fintech.resilience` · Run: `mvn -q test -pl 12-resilience`

---

## 1. The 60-second pitch

Every remote call can be slow, fail, or fail *slowly*. The layered defence, from the outside in:

1. **Timeouts** on every call.
2. **Retries** only for transient errors on idempotent operations, with backoff and jitter.
3. **A circuit breaker** per dependency, to fail fast while it is down.
4. **Bulkheads**, so one dependency cannot take all the threads.
5. **Load shedding** at the edge, rejecting low-priority work first.
6. **Honest fallbacks.** "PENDING, will retry" for a PSP outage. Never "approved".

A card **decline** is a business outcome, not a failure. It is never retried, and it does not count against the breaker.

---

## 2. Core concepts in depth

### 2.1 Timeouts (`HttpTimeoutTest`, `TimeLimiter`)

| Timeout | Protects against | Test |
|---|---|---|
| Connect timeout | Black-holed host or SYN drop | `connectTimeoutAgainstBlackholedAddress` |
| Read (socket) timeout | A server that accepts but answers slowly | `readTimeoutFailsFastInsteadOfHangingForTheServer` (300 ms cut) |
| Overall call budget (`TimeLimiter`) | Multi-step or async calls | `timeLimiterCutsOffSlowCallsAndCancelsTheFuture` |
| Pool acquisition | Exhausted connection pool | HikariCP `connection-timeout` (module 06) |

- **Rule of thumb:** set the timeout slightly above the dependency's p99, and below your own SLO budget minus your processing time.
- **Deadline propagation:** pass the remaining budget downstream (gRPC deadlines, or an `X-Request-Deadline` header). Otherwise a downstream service keeps working after the caller has given up.
- A missing timeout is an unbounded queue in disguise. Threads pile up until the service dies.

### 2.2 Retries with backoff and jitter (`RetryBackoffJitterTest`)

```yaml
resilience4j.retry.instances.psp:
  max-attempts: 3
  wait-duration: 50ms
  enable-exponential-backoff: true      # 50, 100, 200 ...
  exponential-backoff-multiplier: 2
  retry-exceptions:  [PspUnavailableException, TimeoutException]
  ignore-exceptions: [PspDeclinedException]
```

- **Exponential backoff** gives the dependency time to recover.
- **Jitter** prevents synchronised retry storms. Thousands of clients that failed at the same instant would otherwise retry at the same instant. `IntervalFunction.ofExponentialRandomBackoff` and `exponentialBackoffWithJitterSpreadsRetriesOut` show this.
  - **Full jitter:** `sleep = random(0, min(cap, base × 2^n))`.
  - **Decorrelated jitter:** `sleep = min(cap, random(base, prev × 3))`.
- **Retry only:**
  - transient errors (timeouts, 503, connection reset), never 4xx or declines (`retriesOnlyTransientFailuresAndGivesUpAfterMaxAttempts`)
  - idempotent operations. A POST with an idempotency key is fine. Without one, a retry double-charges.
- **Retry amplification:** 3 attempts × 3 layers = 27× load during an outage. Retry at **one** layer, and use a **retry budget** (for example, retries ≤ 10% of requests).

### 2.3 Circuit breaker (`circuitBreakerOpensOnFailureRateFastFailsThenProbesInHalfOpen`)

```
CLOSED --(failure rate ≥ 50% over last 6 calls, min 6)--> OPEN --(500 ms)--> HALF_OPEN
   ^                                                        |                   | 2 probe calls
   +-------------------- probes succeed --------------------+---- probes fail --+→ OPEN
```

```yaml
circuitbreaker.instances.psp:
  sliding-window-type: COUNT_BASED   # or TIME_BASED (last N seconds)
  sliding-window-size: 6
  minimum-number-of-calls: 6
  failure-rate-threshold: 50
  wait-duration-in-open-state: 500ms
  permitted-number-of-calls-in-half-open-state: 2
  record-exceptions: [PspUnavailableException, TimeoutException]
  ignore-exceptions: [PspDeclinedException]     # a decline is not a PSP failure
```

- While **OPEN**, calls fail immediately with `CallNotPermittedException`. There is no load on the dependency, and the fallback runs.
- **Slow-call breaker:** `slowCallRateThreshold` + `slowCallDurationThreshold` catch brown-outs that never return errors.
- Use **one breaker per dependency** (or per failure domain), and expose its state (`/actuator/circuitbreakers`, metric `resilience4j_circuitbreaker_state`).

### 2.4 Bulkhead (`bulkheadCapsConcurrencyAndRejectsTheRestImmediately`)

| Type | Mechanism | Pros | Cons |
|---|---|---|---|
| Semaphore (here) | Limits concurrent calls on the caller's thread | Cheap | Cannot enforce timeouts on blocking I/O itself |
| Thread pool | A dedicated pool and queue per dependency | True isolation, works with `TimeLimiter` | Hand-off cost, more threads |

Size it with **Little's law**: concurrency = throughput × latency. For example, 100 rps × 0.2 s = 20. `max-wait-duration: 0` rejects immediately instead of queueing.

### 2.5 Load shedding (`LoadShedder`, `LoadSheddingFilter`)

```
permits: total 64, low-priority ceiling 48
HIGH (payments)  → admitted while any permit is free
LOW  (reports)   → admitted only while in-flight < 48
otherwise        → 503 + Retry-After: 1   (no queueing)
```

- `excessLoadIsRejectedImmediatelyAndLowPriorityGoesFirst` and `underNormalLoadNothingIsShed`.
- **`LoadSheddingFilterTest`:**
  - `failureInjection_overloadShedsReportsWith503AndRetryAfter` checks that reports are shed while HIGH traffic is still admitted.
  - `checkedExceptionsFromTheChainPropagateUnchanged` covers a bug fixed in this repo. The filter used to wrap `IOException` and `ServletException` in a `RuntimeException`. They now propagate unchanged, and permits are always released.
- **Why shed?** Under overload, queues grow and latency grows. Every request then times out, and goodput drops to zero (congestion collapse). Rejecting early keeps the accepted requests fast.
- **Adaptive concurrency limits** (Netflix `concurrency-limits`, Envoy adaptive concurrency) find the limit automatically from latency.

### 2.6 Composition and aspect order (`ResilientPaymentService`)

Resilience4j's default aspect order, outermost first:

```
Retry → CircuitBreaker → RateLimiter → TimeLimiter → Bulkhead → method
```

- A timeout is recorded by the breaker as a failure, then Retry may try again.
- When the breaker is OPEN, Retry sees `CallNotPermittedException`. Do not retry that. Exclude it, or let the fallback handle it.
- **Gotcha found while building:** put `fallbackMethod` **only on the outermost annotation**. If the inner `@CircuitBreaker` has a fallback, it turns the exception into a normal return value. Retry never retries, and outer observers see "success".

**Fallback selection** picks the most specific exception type:

```java
Result pending(..., PspDeclinedException e)     → DECLINED   (business outcome)
Result pending(..., CallNotPermittedException e) → PENDING    (breaker open, queued)
Result pending(..., Exception e)                 → PENDING    (PSP unavailable)
```

| Test | Shows |
|---|---|
| `transientFailuresAreRetriedTransparently` | Transient failures are retried, invisibly to the caller |
| `declineIsNeverRetriedAndMapsToDeclined` | A decline is not retried and maps to DECLINED |
| `failureInjection_pspOutageOpensTheBreakerAndFallbackQueuesPayments` | An outage opens the breaker, and payments are queued as PENDING |
| `failureInjection_slowPspIsCutOffByTheTimeLimiter` | A slow PSP is cut off by the time limiter |

### 2.7 Honest fallbacks for money

| Situation | Fallback |
|---|---|
| PSP down | `PENDING`. Queue it, retry later with the same idempotency key, and notify the user. |
| FX rate service down | The cached rate with a staleness flag, or refuse to quote. **Never** a made-up rate. |
| Fraud service down | A policy decision: allow under a threshold, or hold for review. Never silently approve everything. |
| Balance service down | Fail. Do not show stale balances as if they were current. |

---

## 3. Code map

| Class | Concept | Test |
|---|---|---|
| `p01_psp/ResilientPaymentService` | Annotations, fallbacks, aspect order | `ResilientPaymentServiceSpringTest` |
| `p01_psp/PspClient`, `FakePsp` | Controllable fake (fail N times, slow, decline) | all |
| `p01_psp/PspUnavailableException`, `PspDeclinedException` | Retryable vs business exception | all |
| `p02_shedding/LoadShedder` | Priority-aware permits | `LoadSheddingTest` |
| `p02_shedding/LoadSheddingFilter` | Servlet filter: 503 + `Retry-After`, exception transparency | `LoadSheddingFilterTest` |
| (programmatic) `CircuitBreaker`, `Bulkhead`, `TimeLimiter`, `Retry` | State machines without Spring | `CircuitBreakerBulkheadTimeoutTest`, `RetryBackoffJitterTest` |
| `RestClient` timeouts | Connect and read | `HttpTimeoutTest` |

---

## 4. Pitfalls

1. **No timeouts.** Java's `HttpURLConnection` defaults to infinite.
2. **Retrying non-idempotent calls** without an idempotency key.
3. **Retrying 4xx or declines.**
4. **Stacked retries** across layers.
5. **A fallback on an inner aspect.** It swallows failures.
6. **A breaker that counts business exceptions,** so it opens because customers have insufficient funds.
7. **Fallbacks that fake success.**
8. **Large queues in front of thread pools.** Latency hides overload until it collapses.
9. **Untested resilience configuration.** Wrong thresholds are discovered during an incident.

---

## 5. Interview Q&A

### Fundamentals

**Q1. Why are timeouts the most important resilience pattern?**
Without them, a slow dependency holds your threads and connections indefinitely. Your service becomes slow, its callers' threads fill up, and the failure cascades. A timeout bounds the damage.

**Q2. What is a circuit breaker?**
A state machine around calls to a dependency. When recent failures exceed a threshold, it *opens* and fails calls immediately for a cool-down period. Then it lets a few probe calls through (*half-open*) and closes again if they succeed.

**Q3. What is a bulkhead?**
Isolating resources (threads, connections, semaphores) per dependency, so that exhausting one does not sink the whole service. The name comes from watertight compartments in ships.

**Q4. Why add jitter to retries?**
To desynchronise clients. Without jitter, all clients retry at the same moments, producing periodic load spikes that can keep a recovering service down.

**Q5. When should you *not* retry?**
- Non-idempotent operations without an idempotency key.
- Client errors (4xx) and business declines.
- When the circuit breaker is open.
- When the deadline has already passed.

### Intermediate

**Q6. Count-based vs time-based sliding windows?**
Count-based looks at the last N calls, which is predictable at any traffic level but slow to react at low traffic. Time-based looks at calls in the last N seconds, which suits steady high traffic. Always set `minimumNumberOfCalls` to avoid opening on 1 failure out of 1.

**Q7. Explain Resilience4j's aspect order and why it matters.**
Retry wraps CircuitBreaker, which wraps RateLimiter, TimeLimiter and Bulkhead. So timeouts count as breaker failures, and retries happen *outside* the breaker. When the breaker opens, retries stop hitting the dependency. Fallbacks belong on the outermost annotation.

**Q8. Semaphore vs thread-pool bulkhead?**
A semaphore is cheap, limits concurrency on the calling thread, and cannot interrupt blocking calls. A thread pool isolates with dedicated threads, so a time limiter can abandon a call, at the cost of context switches and more threads.

**Q9. Load shedding vs rate limiting?**
Rate limiting enforces per-client quotas for fairness, often contractual. Load shedding protects the *server* when total load exceeds capacity, regardless of client, usually by priority. You need both.

**Q10. What is a slow-call breaker and why use it?**
It opens when the fraction of calls slower than a threshold exceeds a rate. Dependencies often degrade by getting slow, not by failing (a brown-out). An error-only breaker never trips while your threads saturate.

### Senior

**Q11. Design resilience for calling three PSPs.**
- Per PSP: timeouts at p99 + margin, a breaker with error and slow-call thresholds, and a bulkhead sized by Little's law.
- Retries happen only within one PSP, with the same idempotency key.
- A **routing layer** fails over to the next PSP when a breaker opens. Failover is safe only if the first attempt definitely did not authorise: query its status, or rely on the PSP's idempotency.
- Track success rate per PSP and route by health and cost.
- Fallback to PENDING plus async retry.
- Run game days with injected PSP outages.

**Q12. How do you prevent retry storms in a deep call graph?**
- Retry only at the edge, or only at the layer that owns idempotency.
- Use retry budgets (token buckets for retries).
- Propagate deadlines so downstream gives up.
- Use breakers to stop calls to dead services.
- Add jitter.
- Return `Retry-After`, and honour it.

**Q13. How would you choose timeout values?**
- Measure the dependency's latency distribution.
- Set the read timeout at roughly p99.9, capped by the caller's budget.
- Work out end-to-end budgets: if your SLO is 1 s and you call A and B sequentially, their timeouts and retries must fit inside 1 s.
- Revisit after incidents, and alert on timeout rates.

**Q14. How do you test resilience?**
- Unit tests of the configured state machines (this module).
- Integration tests with controllable fakes, WireMock delays or Toxiproxy (latency, reset, bandwidth).
- Chaos experiments in staging and production (Chaos Mesh, Gremlin, AWS FIS) with hypotheses and abort conditions.
- Verification through metrics and alerts.

### Scenario

**Q15. The PSP had a 5-minute outage, and afterwards your service stayed down for 20 minutes. Why?**
Likely causes:
- A retry storm when the PSP recovered (no jitter or budget).
- Threads blocked without timeouts, so the service never recovered.
- A queue backlog processed at once (thundering herd).
- A breaker with a long wait time and no half-open probes.

Fixes: timeouts, jittered retries with budgets, breaker probes, rate-limited backlog draining, and load shedding.

**Q16. The breaker keeps opening, but the PSP's dashboard is green.**
- Check what you record. Declines counted as failures? 4xx counted as failures?
- Timeouts too tight for normal p99?
- A shared breaker across endpoints with different latency?

Fix the `record`/`ignore` exception lists and the thresholds, and compare with your own metrics.

**Q17. During Black Friday, report generation is starving payment requests.**
- Priority-based load shedding: reports are LOW and shed first (`LoadShedder`).
- Separate bulkheads or thread pools for reporting.
- Move reports to async jobs on replicas.
- Rate-limit report endpoints per client.

---

## 6. Hands-on drills

1. Turn on `enable-randomized-wait: true` and assert that retry intervals vary.
2. Add `slowCallRateThreshold: 50` / `slowCallDurationThreshold: 200ms` and a test where the PSP is slow but never fails.
3. Add a thread-pool bulkhead to `authorizeAsync` and test rejection.
4. Implement a retry budget: allow retries only while retries/requests < 10% over a sliding window.
