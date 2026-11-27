package com.fintech.problems.p14_retry_scheduler;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;

/**
 * P14: retry failed payment submissions with exponential backoff, a cap, and a dead-letter queue.
 * A min-heap ordered by next attempt time gives O(log n) scheduling and O(k log n) to run k due items.
 * Idempotent scheduling (one entry per payment id) and FATAL outcomes skip straight to dead letter.
 */
public class PaymentRetryScheduler {

    public enum Outcome { SUCCESS, RETRYABLE_FAILURE, FATAL }
    public record DeadLetter(String paymentId, int attempts, String reason) {}
    private record Entry(String paymentId, int attempt, Instant due) {}

    private final PriorityQueue<Entry> queue = new PriorityQueue<>(Comparator.comparing(Entry::due).thenComparing(Entry::paymentId));
    private final Set<String> scheduled = new HashSet<>();
    private final List<DeadLetter> deadLetters = new ArrayList<>();
    private final Clock clock;
    private final int maxAttempts;
    private final Duration base, cap;

    public PaymentRetryScheduler(Clock clock, int maxAttempts, Duration base, Duration cap) {
        this.clock = clock; this.maxAttempts = maxAttempts; this.base = base; this.cap = cap;
    }

    public synchronized boolean schedule(String paymentId) {
        if (!scheduled.add(paymentId)) return false;
        queue.add(new Entry(paymentId, 1, Instant.now(clock)));
        return true;
    }

    /** Run everything due now; returns ids that succeeded in this pass. */
    public synchronized List<String> runDue(Function<String, Outcome> attempt) {
        List<String> succeeded = new ArrayList<>();
        Instant now = Instant.now(clock);
        while (!queue.isEmpty() && !queue.peek().due().isAfter(now)) {
            Entry e = queue.poll();
            Outcome o;
            try {
                o = attempt.apply(e.paymentId());
            } catch (RuntimeException ex) {
                o = Outcome.RETRYABLE_FAILURE;                       // unknown error: treat as transient
            }
            switch (o) {
                case SUCCESS -> { succeeded.add(e.paymentId()); scheduled.remove(e.paymentId()); }
                case FATAL -> dead(e, "fatal");
                case RETRYABLE_FAILURE -> {
                    if (e.attempt() >= maxAttempts) dead(e, "max attempts");
                    else queue.add(new Entry(e.paymentId(), e.attempt() + 1, now.plus(backoff(e.attempt()))));
                }
            }
        }
        return succeeded;
    }

    /** base * 2^(attempt-1), capped. (Add jitter in production; omitted to keep the schedule testable.) */
    Duration backoff(int attempt) {
        long ms = base.toMillis() << Math.min(attempt - 1, 30);
        return Duration.ofMillis(Math.min(ms, cap.toMillis()));
    }

    private void dead(Entry e, String reason) {
        deadLetters.add(new DeadLetter(e.paymentId(), e.attempt(), reason));
        scheduled.remove(e.paymentId());
    }

    public synchronized Optional<Instant> nextDue() { return Optional.ofNullable(queue.peek()).map(Entry::due); }
    public synchronized List<DeadLetter> deadLetters() { return List.copyOf(deadLetters); }
}
