package com.fintech.livecoding.p02_hitcounter;

import java.util.function.LongSupplier;

/**
 * Task 2 (15 min): count requests in the last N seconds (e.g. API calls per merchant for rate limiting dashboards).
 * Circular buffer of N one-second buckets: each bucket stores its second and its count. A stale bucket is reset
 * lazily when reused. O(1) hit, O(N) count, O(N) memory regardless of traffic.
 */
public class HitCounter {

    private final int windowSeconds;
    private final long[] bucketSecond;
    private final long[] bucketCount;
    private final LongSupplier clockSeconds;

    public HitCounter(int windowSeconds, LongSupplier clockSeconds) {
        this.windowSeconds = windowSeconds;
        this.bucketSecond = new long[windowSeconds];
        this.bucketCount = new long[windowSeconds];
        java.util.Arrays.fill(bucketSecond, Long.MIN_VALUE);
        this.clockSeconds = clockSeconds;
    }

    public synchronized void hit() {
        long now = clockSeconds.getAsLong();
        int i = (int) Math.floorMod(now, (long) windowSeconds);
        if (bucketSecond[i] != now) { bucketSecond[i] = now; bucketCount[i] = 0; }
        bucketCount[i]++;
    }

    public synchronized long count() {
        long now = clockSeconds.getAsLong();
        long total = 0;
        for (int i = 0; i < windowSeconds; i++) {
            if (bucketSecond[i] != Long.MIN_VALUE && now - bucketSecond[i] < windowSeconds) total += bucketCount[i];
        }
        return total;
    }
}
