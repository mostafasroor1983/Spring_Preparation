package com.fintech.coordination.p05_ratelimit;

import java.time.Clock;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Token bucket per key: {@code capacity} tokens burst, refilled at {@code refillPerSecond}. O(1) memory per key,
 * lazy refill computed from elapsed time (no background thread). This is the algorithm behind most API gateways
 * (Spring Cloud Gateway's RequestRateLimiter, Envoy, Bucket4j).
 */
public class TokenBucketRateLimiter {

    private record Bucket(double tokens, long lastRefillMillis) {}

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();
    private final int capacity;
    private final double refillPerSecond;
    private final Clock clock;

    public TokenBucketRateLimiter(int capacity, double refillPerSecond, Clock clock) {
        if (capacity < 1) throw new IllegalArgumentException("capacity must be >= 1");
        if (!(refillPerSecond > 0) || Double.isInfinite(refillPerSecond)) throw new IllegalArgumentException("refillPerSecond must be a positive number");
        this.capacity = capacity;
        this.refillPerSecond = refillPerSecond;
        this.clock = Objects.requireNonNull(clock);
    }

    /** @return true if one token was taken, false if the caller must be throttled (HTTP 429 + Retry-After). */
    public boolean tryAcquire(String key) {
        long now = clock.millis();
        boolean[] allowed = {false};
        buckets.compute(key, (k, b) -> {
            double tokens = b == null ? capacity : refilled(b, now);
            if (tokens >= 1) { allowed[0] = true; tokens -= 1; }
            // never move the timestamp backwards: after a clock step back, elapsed time stays 0 until "now" catches up
            return new Bucket(tokens, b == null ? now : Math.max(now, b.lastRefillMillis()));
        });
        return allowed[0];
    }

    public double availableTokens(String key) {
        Bucket b = buckets.get(key);
        return b == null ? capacity : refilled(b, clock.millis());
    }

    /**
     * Removes buckets that have refilled to capacity. A full bucket behaves exactly like an absent one, so this never
     * changes a decision; it bounds memory by the number of recently active keys instead of every key ever seen.
     * Call it periodically (e.g. from a scheduler every few seconds).
     *
     * @return the number of buckets removed
     */
    public int evictFullBuckets() {
        long now = clock.millis();
        int[] removed = {0};
        buckets.forEach((key, b) -> {
            if (refilled(b, now) >= capacity && buckets.remove(key, b)) removed[0]++;   // remove only if unchanged
        });
        return removed[0];
    }

    /** Buckets currently held in memory: export it as a gauge to watch the limiter's footprint. */
    public int trackedKeys() {
        return buckets.size();
    }

    private double refilled(Bucket b, long now) {
        long elapsed = Math.max(0, now - b.lastRefillMillis());          // clock stepped back: no refill, no drain
        return Math.min(capacity, b.tokens() + elapsed / 1000.0 * refillPerSecond);
    }
}
