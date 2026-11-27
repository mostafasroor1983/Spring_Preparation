package com.fintech.coordination.p05_ratelimit;

import java.time.Clock;
import java.util.Map;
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
        this.capacity = capacity;
        this.refillPerSecond = refillPerSecond;
        this.clock = clock;
    }

    /** @return true if one token was taken, false if the caller must be throttled (HTTP 429 + Retry-After). */
    public boolean tryAcquire(String key) {
        long now = clock.millis();
        boolean[] allowed = {false};
        buckets.compute(key, (k, b) -> {
            double tokens = capacity;
            if (b != null) {
                double refilled = (now - b.lastRefillMillis()) / 1000.0 * refillPerSecond;
                tokens = Math.min(capacity, b.tokens() + refilled);
            }
            if (tokens >= 1) { allowed[0] = true; tokens -= 1; }
            return new Bucket(tokens, now);
        });
        return allowed[0];
    }

    public double availableTokens(String key) {
        Bucket b = buckets.get(key);
        if (b == null) return capacity;
        return Math.min(capacity, b.tokens() + (clock.millis() - b.lastRefillMillis()) / 1000.0 * refillPerSecond);
    }
}
