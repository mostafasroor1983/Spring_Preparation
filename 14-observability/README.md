# 14 Observability: Micrometer, OpenTelemetry tracing, correlation ids, SLO alerts

**Package:** `com.fintech.observability` · **Run:** `mvn -q test -pl 14-observability`

**Study order (dependency-numbered packages, stages, checkpoints):** [STUDY-ORDER.md](STUDY-ORDER.md) · **Misconceptions and advanced topics:** [MISCONCEPTIONS.md](MISCONCEPTIONS.md) · **Deep-dive study guide:** [INTERVIEW-GUIDE.md](INTERVIEW-GUIDE.md) (concepts, code map, pitfalls, graded interview Q&A, drills).

| Concern | Code | Test |
|---|---|---|
| Observation API (timer + span + logs in one) | `p02_payment/PaymentService` (`Observation.createNotStarted(...).observe(...)`) | timer counts per error tag, span attributes, error status |
| Business metrics | `payments.processed{outcome,currency}` counter, `payments.amount` summary | `businessMetricsTimersAndSloSlisAreRecorded` |
| Distributed tracing (OTel bridge, W3C) | auto-instrumented server + `RestClient` from the observed builder | one trace id across 4 spans; downstream receives `traceparent` |
| Correlation id | `p01_web/CorrelationIdFilter` (validate/generate, MDC, response header, span tag) + client interceptor | header echoed, forwarded downstream, in logs; log-injection value replaced |
| Log correlation | `logging.pattern.level` with `traceId`, `spanId`, `correlationId` | `OutputCaptureExtension` asserts both ids in log lines |
| Prometheus | `/actuator/prometheus`, SLO buckets (100ms/300ms/1s), common `application` tag | `prometheusScrapeExposesSloBuckets...` |
| SLIs from live metrics | `p03_slo/LiveSloService` (availability, latency via SLO bucket) | 19/20 good after a fault-injected 502 |
| SLO alerting | `p03_slo/Slo`, `p03_slo/BurnRateAlerter`, `prometheus/slo-alerts.yml` | fast burn pages, resolved incident resets, blip ignored, slow burn tickets |

Tests use `@AutoConfigureObservability` (Boot test slices disable tracing/metrics export otherwise) and an `InMemorySpanExporter` with a `SimpleSpanProcessor`.

## Three pillars, one id

- **Metrics** answer "is something wrong?" cheaply (aggregatable, alertable). Keep tags low-cardinality: never user ids, payment ids, amounts or raw URLs (use URI templates).
- **Traces** answer "where?" for one request across services. Propagate W3C `traceparent`; sample (head 1-10 % or tail sampling in the OTel Collector to keep all errors/slow traces).
- **Logs** answer "why?" with detail. Structured (JSON) in production, always carrying `traceId` and `correlationId`. Never log PAN, CVV, full account numbers or secrets.

## SLOs and alerting

- SLI = good events / valid events (availability: non-5xx; latency: under 300 ms; correctness: reconciled).
- SLO = target over a window (99.9 % / 30 d => 43 min of budget). Error budget policy: when exhausted, freeze features and fix reliability.
- Alert on **burn rate**, not on raw error rate or CPU. Multi-window (long for significance, short for fast reset) multi-burn-rate rules give low noise and fast detection.

## Trade-offs

| Choice | Notes |
|---|---|
| Percentile histograms vs client-side percentiles | Histograms aggregate across instances (PromQL `histogram_quantile`); client-side percentiles cannot be averaged. SLO buckets are the cheapest exact answer for a threshold. |
| Head vs tail sampling | Head is cheap and consistent but drops interesting traces; tail (collector) keeps errors/slow traces at the cost of buffering. |
| Correlation id vs trace id | Trace ids may be regenerated at trust boundaries and sampled away; a correlation id is a stable, customer-quotable handle. Use both. |
| Pull (Prometheus) vs push (OTLP metrics) | Pull: simple, health-aware; push: works for short-lived jobs and behind NAT. |

## Interview Q&A

**Q: What is an Observation in Micrometer 1.10+?** A single instrumentation point; handlers turn it into a timer (metrics), a span (tracing) and MDC entries (logging). Instrument once, get all three.

**Q: How does trace context cross a Kafka hop?** The same propagation: headers on the record (`traceparent`); Spring Kafka has observation support (`observationEnabled=true` on the template and container).

**Q: How do you avoid a cardinality explosion?** Bounded tag values only, URI templates, `MeterFilter.maximumAllowableTags`, deny high-cardinality tags, review new metrics in code review.

**Q: Which latency statistic do you alert on?** A threshold-based SLI ("99 % under 300 ms") using histogram buckets, not averages. Averages hide tail latency; p99 from one instance cannot be aggregated.

**Q: What are the RED and USE methods?** RED for services: Rate, Errors, Duration. USE for resources: Utilisation, Saturation, Errors (connection pool active/pending, thread pool queue, GC).

**Q: Why 14.4?** Burning 2 % of a 30-day budget in 1 hour: 0.02 x 720 h = 14.4x the sustainable rate.
