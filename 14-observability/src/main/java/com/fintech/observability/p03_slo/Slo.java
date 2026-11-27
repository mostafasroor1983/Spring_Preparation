package com.fintech.observability.p03_slo;

import java.time.Duration;

/**
 * Service level objective: target fraction of good events over a rolling window.
 * Error budget = 1 - target (e.g. 99.9 % over 30 days = 43.2 minutes of full outage).
 */
public record Slo(String name, double target, Duration window) {
    public Slo {
        if (target <= 0 || target >= 1) throw new IllegalArgumentException("target must be in (0,1)");
    }

    public double errorBudget() { return 1 - target; }

    /** How many times faster than "exactly exhausting the budget over the window" we are burning it. */
    public double burnRate(long good, long bad) {
        long total = good + bad;
        if (total == 0) return 0;
        return ((double) bad / total) / errorBudget();
    }

    public Duration budgetAsDowntime() {
        return Duration.ofSeconds((long) (window.toSeconds() * errorBudget()));
    }
}
