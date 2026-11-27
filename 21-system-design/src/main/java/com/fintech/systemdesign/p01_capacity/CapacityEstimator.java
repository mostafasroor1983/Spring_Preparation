package com.fintech.systemdesign.p01_capacity;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Locale;

/**
 * Back-of-the-envelope maths used in every design's "Estimation" section (so the numbers are reproducible).
 * avg TPS = daily / 86,400; peak TPS = ceil(avg x peak factor);
 * storage = daily x record bytes x 365 x years x replication (decimal TB).
 */
public final class CapacityEstimator {
    private CapacityEstimator() {}

    public record Spec(long dailyEvents, double peakFactor, long recordBytes, int retentionYears, int replication) {}

    /**
     * Storage and bandwidth are kept as exact decimals: formatting a double like 229.95 can print 229.9 or 230.0
     * depending on the language (binary representation), so the docs and this class would disagree.
     */
    public record Estimate(long avgTps, long peakTps, BigDecimal storageTbExact, BigDecimal writeMbExact) {
        public double storageTb() { return storageTbExact.doubleValue(); }
        public double writeMbPerSecPeak() { return writeMbExact.doubleValue(); }
        public String avgTpsText() { return String.format(Locale.ROOT, "%,d", avgTps); }
        public String peakTpsText() { return String.format(Locale.ROOT, "%,d", peakTps); }
        public String storageText() { return storageTbExact.setScale(1, RoundingMode.HALF_UP).toPlainString() + " TB"; }
        public String writeText() { return writeMbExact.setScale(1, RoundingMode.HALF_UP).toPlainString() + " MB/s"; }
    }

    public static Estimate estimate(Spec s) {
        double avg = s.dailyEvents() / 86_400.0;
        long peak = (long) Math.ceil(avg * s.peakFactor());
        BigDecimal storage = BigDecimal.valueOf(s.dailyEvents()).multiply(BigDecimal.valueOf(s.recordBytes()))
                .multiply(BigDecimal.valueOf(365L * s.retentionYears() * s.replication())).movePointLeft(12);
        BigDecimal writeMb = BigDecimal.valueOf(peak).multiply(BigDecimal.valueOf(s.recordBytes())).movePointLeft(6);
        return new Estimate(Math.round(avg), peak, storage, writeMb);
    }

    /** Little's law: concurrent requests in flight = throughput x latency. Sizes pools and bulkheads. */
    public static long concurrency(long tps, double latencySeconds) {
        return (long) Math.ceil(tps * latencySeconds);
    }

    /** Availability of components in series multiplies (each hop lowers it). */
    public static double seriesAvailability(double... components) {
        double a = 1;
        for (double c : components) a *= c;
        return a;
    }

    /** Redundant replicas in parallel: fails only if all fail. */
    public static double parallelAvailability(double component, int replicas) {
        return 1 - Math.pow(1 - component, replicas);
    }
}
