package com.fintech.resilience.p02_shedding;

import java.util.concurrent.Semaphore;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * Admission control: cap in-flight work and reject the excess immediately (HTTP 503 + Retry-After) instead of
 * queueing until everything times out. Priority classes reserve capacity for what matters: when the system is
 * above {@code lowPriorityLimit}, low-priority traffic (reports, exports) is shed first so payments still flow.
 *
 * <p>Smarter variants: adaptive limits (Netflix concurrency-limits, gradient/Vegas), CoDel queueing, or
 * rejecting based on measured latency. The principle stays: fail fast, protect the core, degrade gracefully.</p>
 */
public class LoadShedder {

    public enum Priority { HIGH, LOW }

    public static class SheddedException extends RuntimeException {
        public SheddedException(Priority p) { super("overloaded, shed " + p + " priority request"); }
    }

    private final Semaphore inFlight;
    private final int totalLimit;
    private final int lowPriorityLimit;
    private final AtomicInteger shed = new AtomicInteger();

    public LoadShedder(int totalLimit, int lowPriorityLimit) {
        this.inFlight = new Semaphore(totalLimit);
        this.totalLimit = totalLimit;
        this.lowPriorityLimit = lowPriorityLimit;
    }

    public <T> T execute(Priority priority, Supplier<T> work) {
        int current = totalLimit - inFlight.availablePermits();
        if (priority == Priority.LOW && current >= lowPriorityLimit) {
            shed.incrementAndGet();
            throw new SheddedException(priority);
        }
        if (!inFlight.tryAcquire()) {                 // no waiting: queueing is how overload turns into collapse
            shed.incrementAndGet();
            throw new SheddedException(priority);
        }
        try {
            return work.get();
        } finally {
            inFlight.release();
        }
    }

    public int shedCount() { return shed.get(); }
    public int inFlight() { return totalLimit - inFlight.availablePermits(); }
}
