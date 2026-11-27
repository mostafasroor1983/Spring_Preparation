package com.fintech.platform.p03_scaling;

/**
 * The Kubernetes HPA algorithm (autoscaling/v2), so its behaviour can be reasoned about in an interview:
 * desired = ceil(current * currentMetric / targetMetric), skipped within a 10 % tolerance band, clamped to
 * [min, max], and scale-down limited by the stabilization window (the max of recent recommendations).
 */
public final class HpaCalculator {
    private HpaCalculator() {}

    public static final double TOLERANCE = 0.10;

    public static int desiredReplicas(int current, double currentMetric, double targetMetric, int min, int max) {
        double ratio = currentMetric / targetMetric;
        int desired = Math.abs(ratio - 1.0) <= TOLERANCE ? current : (int) Math.ceil(current * ratio);
        return Math.max(min, Math.min(max, desired));
    }

    /** Scale-down stabilization: use the highest recommendation seen in the window to avoid flapping. */
    public static int stabilizedScaleDown(int[] recommendationsInWindow) {
        int highest = 0;
        for (int r : recommendationsInWindow) highest = Math.max(highest, r);
        return highest;
    }
}
