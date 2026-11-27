# 14 Observability: Interview Guide

> Micrometer Observation API, business metrics, Prometheus with SLO histogram buckets, OpenTelemetry tracing over W3C `traceparent`, correlation ids and MDC, log correlation, SLIs and SLOs, error budgets, and multi-window multi-burn-rate alerting.
> Code: `com.fintech.observability` · Run: `mvn -q test -pl 14-observability`

---

## 1. The 60-second pitch

- **Instrument once with the Micrometer Observation API.** One `Observation` produces a **timer** (metrics), a **span** (tracing) and **MDC context** (logs).
- **The three signals share ids.** Every log line carries the `traceId` and a customer-quotable `correlationId`.
- **Define SLIs as good events over valid events.** Set SLOs on them, and alert on **error-budget burn rate**, not on CPU or raw error counts. A multi-window, multi-burn-rate setup pages fast for real incidents, ignores blips, and resets quickly once the incident is fixed.

All of this is asserted in tests, including the alert maths.

---

## 2. Core concepts in depth

### 2.1 The three pillars, joined by ids

| Signal | Answers | Cost | Key rule |
|---|---|---|---|
| Metrics | *Is* something wrong? Trends, alerts. | Cheap, aggregatable | **Low cardinality**: no user ids, payment ids, amounts or raw URLs |
| Traces | *Where* is it wrong, for one request across services? | Medium. Sample them. | Propagate W3C `traceparent` everywhere, including Kafka headers |
| Logs | *Why*? Details. | Expensive at volume | Structured JSON, with `traceId` and `correlationId`. **No PAN, CVV or secrets.** |

### 2.2 Micrometer Observation (`PaymentService`)

```java
Observation.createNotStarted("payments.process", registry)
    .lowCardinalityKeyValue("currency", currency)     // → metric tag + span attribute
    .highCardinalityKeyValue("payment.id", id)        // → span attribute ONLY (never a metric tag)
    .observe(() -> doProcess(...));                   // timer + span + error status + MDC
```

- **Handlers:** `DefaultMeterObservationHandler` produces timers, `TracingObservationHandler` (Micrometer Tracing → OTel bridge) produces spans, and log correlation fills the MDC.
- **Business metrics:** a `payments.processed{outcome,currency}` counter and a `payments.amount` distribution summary (`businessMetricsTimersAndSloSlisAreRecorded`).
- **Auto-instrumentation:** server requests (`http.server.requests`) and `RestClient` built from the **observed** `RestClient.Builder` bean (`HttpClientConfig`). Calling `RestClient.create()` yourself bypasses observation.

### 2.3 Prometheus and histograms

```yaml
management:
  metrics:
    distribution:
      slo.http.server.requests: 100ms,300ms,1s   # exact buckets at SLO thresholds
    tags.application: ${spring.application.name}
  endpoints.web.exposure.include: health,prometheus
```

- `/actuator/prometheus` exposes `http_server_requests_seconds_bucket{le="0.3",...}` (`prometheusScrapeExposesSloBucketsAndCommonTags`).
- **Why buckets, not client-side percentiles?** Histograms can be aggregated across instances (`histogram_quantile(0.99, sum by (le) (rate(..._bucket[5m])))`). A p99 computed inside each instance cannot be averaged. A bucket at exactly 300 ms gives an **exact** "% under 300 ms" SLI.

### 2.4 Distributed tracing (`TracingAndCorrelationTest`)

```
client → [server span: POST /payments] → [custom span: payments.process] → [client span: RestClient → fraud]
                                                                              └→ [server span: fraud service]
traceparent: 00-<32-hex traceId>-<16-hex spanId>-01
```

- `oneTraceSpansServerCustomClientAndDownstreamServerSpans`: one trace id across **4 spans**, and the downstream service receives `traceparent`.
- `failureInjection_downstreamErrorMarksSpansAsErrors`: a 502 downstream sets error status on the spans.
- **Tests:** `@AutoConfigureObservability` (Boot test slices disable it otherwise), plus `InMemorySpanExporter` with `SimpleSpanProcessor` (`TestTracingConfig`).

| Sampling | Pros | Cons |
|---|---|---|
| Head (decide at the root, e.g. 10%) | Cheap and consistent | Drops interesting traces at random |
| Tail (OTel Collector `tail_sampling`) | Keeps 100% of errors and slow traces | Buffers spans, which costs collector memory |

### 2.5 Correlation id (`CorrelationIdFilter`)

1. Read `X-Correlation-Id`. If it is missing or **invalid**, generate a UUID. The id is validated against a strict pattern, so a value like `abc\nFAKE LOG LINE` is replaced: this prevents log injection (`missingOrMaliciousCorrelationIdIsReplaced`).
2. Put it in the MDC, echo it in the response header, and tag the current span.
3. A client interceptor forwards it downstream.
4. `logging.pattern.level: "%5p [${spring.application.name},%X{traceId:-},%X{spanId:-},%X{correlationId:-}]"`. `OutputCaptureExtension` asserts that both ids appear in the log lines.
5. **Clear the MDC in `finally`.** Threads are pooled.

**Correlation id vs trace id:** trace ids may be resampled, or restarted at trust boundaries. A correlation id is stable and can be quoted by support and customers (module 02 returns it in 500 responses).

### 2.6 SLIs, SLOs and error budgets (`p03_slo/`)

| Term | Definition | Example |
|---|---|---|
| SLI | good events / valid events | Non-5xx / all requests. Requests under 300 ms / all requests. |
| SLO | Target for the SLI over a window | 99.9% over 30 days |
| Error budget | 1 − SLO | 0.1% of 30 d ≈ **43.2 minutes** |
| Burn rate | Actual error rate / budgeted error rate | Burn rate 1 spends the budget in exactly 30 days |

`LiveSloService` computes availability and latency SLIs from live Micrometer meters. After a fault-injected 502 it shows 19/20 good.

### 2.7 Multi-window, multi-burn-rate alerts (`BurnRateAlerter`, `prometheus/slo-alerts.yml`)

| Severity | Long window | Short window | Burn rate | Budget spent when it fires |
|---|---|---|---|---|
| Page | 1 h | 5 min | **14.4** | 2% in 1 h |
| Page | 6 h | 30 min | 6 | 5% in 6 h |
| Ticket | 3 d | 6 h | 1 | 10% in 3 d |

- **Why 14.4?** 2% of a 30-day budget in 1 hour: 0.02 × 720 h / 1 h = 14.4.
- **The long window** gives statistical significance. **The short window** must also be burning, so the alert *resets quickly* after a fix (`alertResetsQuicklyOnceTheIncidentIsFixedThanksToTheShortWindow`).
- **Tests:**
  - `errorBudgetArithmetic`
  - `healthyServiceDoesNotAlert`
  - `fastBurnPages`
  - `shortSpikeAloneDoesNotPage`
  - `slowSustainedBurnOpensATicket`

### 2.8 RED and USE

- **RED (services):** Rate, Errors, Duration, for every endpoint and dependency.
- **USE (resources):** Utilisation, Saturation, Errors, for the Hikari pool (active, pending), thread pools (queue size), GC pauses, CPU throttling and Kafka consumer lag.

---

## 3. Code map

| Class | Concept | Test |
|---|---|---|
| `p02_payment/PaymentService` | Observation + business metrics | `MetricsAndSloTest` |
| `p02_payment/PaymentController`, `FraudController` | Server spans, simulated downstream | `TracingAndCorrelationTest` |
| `p01_web/CorrelationIdFilter` | Validate or generate, MDC, header, span tag | `missingOrMaliciousCorrelationIdIsReplaced` |
| `p01_web/HttpClientConfig` | Observed `RestClient` + correlation interceptor | trace test |
| `p03_slo/Slo`, `LiveSloService` | SLI computation | `MetricsAndSloTest` |
| `p03_slo/BurnRateAlerter` | Multi-window multi-burn-rate logic | `BurnRateAlerterTest` |
| `prometheus/slo-alerts.yml` | The same rules as PromQL | (reference) |
| `test/TestTracingConfig` | In-memory span exporter | trace tests |

---

## 4. Pitfalls

1. **High-cardinality tags** (user id, raw URI `/accounts/123`) blow up Prometheus memory.
2. **Alerting on averages or CPU.** Averages hide tail pain, and CPU is not user pain.
3. **Alerting on raw error rates** without budgets. Either noisy or too slow.
4. **Building clients without the observed builder.** No spans, and a broken trace.
5. **MDC leaking across pooled threads,** or lost on async hops. Use a context-propagating executor.
6. **Sensitive data in logs or span attributes.** PCI DSS and GDPR violations.
7. **Logging every request at INFO** at high volume. Costly and noisy. Sample, or use metrics.
8. **Dashboards without SLOs.** Lots of graphs, no decisions.

---

## 5. Interview Q&A

### Fundamentals

**Q1. Metrics vs logs vs traces?**
Metrics are numeric time series. They are cheap and aggregatable, and used for alerting. Logs are discrete events with detail, used for debugging. Traces are causally linked spans of one request across services, used to locate latency and errors.

**Q2. What is Micrometer?**
A vendor-neutral metrics facade for the JVM (like SLF4J for metrics), with registries for Prometheus, Datadog, OTLP and more. Since 1.10, its Observation API also drives tracing through Micrometer Tracing.

**Q3. What is an SLO and an error budget?**
An SLO is a target for a user-centric SLI over a window, for example 99.9% of requests succeed over 30 days. The error budget is the allowed unreliability (0.1%). Spending it gates releases, and a remaining budget allows risk.

**Q4. What is W3C Trace Context?**
A standard header, `traceparent: version-traceid-parentid-flags`, plus `tracestate` for vendor data. It lets traces propagate across languages and vendors.

**Q5. Why should metric tags be low-cardinality?**
Each unique tag combination is a separate time series. A payment-id tag means millions of series, which overwhelms Prometheus memory and query speed. Put high-cardinality data in traces and logs.

### Intermediate

**Q6. How do you measure latency for an SLO correctly?**
Count requests below the threshold using histogram buckets (an SLO bucket at 300 ms), and compute good over total across all instances. Don't average, and don't use per-instance percentiles.

**Q7. Explain burn-rate alerting.**
Burn rate is how fast the error budget is consumed relative to plan. Page when burn is high over both a long window (significance) and a short window (still happening). For example, 14.4× over 1 h and 5 min spends 2% of the monthly budget in one hour. File tickets for slow, sustained burns.

**Q8. How do traces propagate through Kafka?**
The producer injects `traceparent` into record headers. The consumer extracts it and starts a child span, or a linked span for batch consumption. Spring Kafka supports this with `observationEnabled=true` on the template and listener container.

**Q9. Head vs tail sampling?**
Head sampling decides at the start of a trace. It is cheap but random, so it misses rare errors. Tail sampling decides after the trace completes, in the collector, and can keep all errors and slow traces, at the cost of buffering and infrastructure.

**Q10. Why a correlation id if you have a trace id?**
Trace ids can be sampled away, regenerated at boundaries, or are not exposed to customers. A correlation id is a stable, user-quotable handle. Return it in responses and error pages so support can find the logs.

### Senior

**Q11. Define SLOs for a payment authorisation API.**
- **Availability SLI:** non-5xx responses (excluding 4xx and declines) over valid requests, 99.95% over 30 d.
- **Latency SLI:** authorisations under 500 ms, 99% over 30 d.
- **Correctness SLI:** authorisations reconciled with the PSP within 24 h, 99.999%.
- Measure at the load balancer or gateway, closest to the user.
- Set an error budget policy: freeze risky deploys when the budget is spent.
- Track SLOs per critical dependency too.

**Q12. How do you design observability for a new microservice platform?**
- An OTel SDK or agent, with Micrometer in Spring.
- An OTel Collector as a gateway for sampling, PII scrubbing and routing.
- Prometheus or Mimir for metrics, Tempo or Jaeger for traces, Loki or Elasticsearch for logs.
- Exemplars that link metrics to traces.
- Standard RED dashboards generated per service, and SLOs as code (Sloth, Pyrra).
- Runbooks linked from alerts, and log redaction at source.

**Q13. How do you prevent PII and PCI data from reaching logs and traces?**
- Mask at the source: `toString` overrides on DTOs, Logback masking converters, and an allow-list of logged fields.
- Collector processors that scrub attributes.
- Tests that scan log output for PAN patterns (Luhn-valid 13–19 digits).
- Restricted log access with retention limits.

**Q14. Metrics cost exploded. What do you do?**
- Find the top series by metric name and label (`topk(count by (__name__))`).
- Drop high-cardinality labels with `MeterFilter`s or relabelling.
- Reduce histogram buckets (only the SLO buckets).
- Lower the scrape frequency for low-value metrics.
- Aggregate at the collector.
- Add review gates for new metrics.

### Scenario

**Q15. A customer reports a failed payment at 10:42 with correlation id X. Walk through it.**
1. Search logs for X to get the `traceId`.
2. Open the trace and find the failing span (a fraud-service timeout) and its attributes.
3. Check that service's RED dashboard at 10:42 for a broader issue.
4. Check deploy markers.
5. If it was systemic, check SLO burn and open an incident. If not, it is a single-request bug.

**Q16. The alert fires constantly and is ignored.**
- Replace threshold alerts with SLO burn-rate alerts, and remove cause-based alerts (CPU, single-pod restarts) from paging. Route those to dashboards or tickets.
- Make sure every page is actionable, with a runbook.
- Review alert quality monthly.

**Q17. Traces stop at the service boundary.**
Check:
- Was the client built from the observed builder?
- Does async work lose the context (no context-propagating executor)?
- Does the gateway strip `traceparent`?
- Do the services use different propagation formats (B3 vs W3C)?
- Does the sampling decision differ (a downstream ignoring the `sampled` flag)?

---

## 6. Hands-on drills

1. Add a `payments.declined{reason}` counter. Make `reason` bounded (an enum) and test that unknown reasons map to `OTHER`.
2. Add a 6 h / 30 min window at a burn rate of 6 to `BurnRateAlerter`, with a test.
3. Propagate the correlation id through an `@Async` method using a `TaskDecorator`.
4. Add exemplars, and explain how they link a latency bucket to a trace.
