package com.fintech.cicd.p02_release;

/**
 * Automated canary analysis (what Argo Rollouts / Flagger / Kayenta do): compare the canary's metrics with the
 * baseline running the old version over the same period, then PROMOTE, ROLLBACK or keep WAITING.
 * Money-moving services also check business metrics (decline rate, reconciliation breaks), not just HTTP errors.
 */
public class CanaryGate {

    public enum Decision { PROMOTE, ROLLBACK, WAIT }

    public record Metrics(long requests, long errors, double p99Millis, long reconciliationBreaks) {
        double errorRate() { return requests == 0 ? 0 : (double) errors / requests; }
    }

    private final double maxErrorRateIncrease;
    private final double maxP99Ratio;
    private final long minRequests;

    public CanaryGate(double maxErrorRateIncrease, double maxP99Ratio, long minRequests) {
        this.maxErrorRateIncrease = maxErrorRateIncrease;
        this.maxP99Ratio = maxP99Ratio;
        this.minRequests = minRequests;
    }

    public Decision evaluate(Metrics baseline, Metrics canary) {
        if (canary.reconciliationBreaks() > 0) return Decision.ROLLBACK;                       // money correctness: zero tolerance
        if (canary.requests() < minRequests) return Decision.WAIT;                              // not statistically meaningful yet
        if (canary.errorRate() - baseline.errorRate() > maxErrorRateIncrease) return Decision.ROLLBACK;
        if (baseline.p99Millis() > 0 && canary.p99Millis() / baseline.p99Millis() > maxP99Ratio) return Decision.ROLLBACK;
        return Decision.PROMOTE;
    }
}
