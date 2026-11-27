package com.fintech.observability.p03_slo;

import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import io.micrometer.core.instrument.distribution.CountAtBucket;
import org.springframework.stereotype.Service;

import java.time.Duration;

/**
 * Computes SLIs from the live MeterRegistry, the same way PromQL would from the scraped series:
 * availability = non-5xx / all, latency = requests faster than the threshold / all (needs an SLO histogram
 * bucket at that threshold: management.metrics.distribution.slo.http.server.requests).
 */
@Service
public class LiveSloService {

    public record Sli(long total, long good, double ratio) {}

    private final MeterRegistry registry;

    public LiveSloService(MeterRegistry registry) { this.registry = registry; }

    public Sli availability(String uri) {
        long total = 0, bad = 0;
        for (Timer t : registry.find("http.server.requests").tag("uri", uri).timers()) {
            total += t.count();
            String status = t.getId().getTag("status");
            if (status != null && status.startsWith("5")) bad += t.count();
        }
        return new Sli(total, total - bad, total == 0 ? 1.0 : (double) (total - bad) / total);
    }

    public Sli latency(String uri, Duration threshold) {
        long total = 0, fast = 0;
        for (Timer t : registry.find("http.server.requests").tag("uri", uri).timers()) {
            total += t.count();
            for (CountAtBucket b : t.takeSnapshot().histogramCounts()) {
                if (b.bucket(java.util.concurrent.TimeUnit.NANOSECONDS) == threshold.toNanos()) fast += (long) b.count();
            }
        }
        return new Sli(total, fast, total == 0 ? 1.0 : (double) fast / total);
    }
}
