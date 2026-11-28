package com.fintech.coordination;

import com.fintech.coordination.p04_hashing.ConsistentHashRing;
import com.fintech.coordination.p05_ratelimit.TokenBucketRateLimiter;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

class HashingAndRateLimitTest {

    @Test
    void consistentHashingSpreadsKeysAndMovesOnlyAFractionWhenANodeJoins() {
        var ring = new ConsistentHashRing<String>(150);
        List.of("n1", "n2", "n3", "n4").forEach(ring::add);
        List<String> keys = IntStream.range(0, 20_000).mapToObj(i -> "acct-" + i).toList();

        Map<String, Integer> load = new HashMap<>();
        Map<String, String> before = new HashMap<>();
        for (String k : keys) { String n = ring.nodeFor(k); before.put(k, n); load.merge(n, 1, Integer::sum); }
        load.values().forEach(c -> assertThat(c).isBetween(3_500, 6_500));   // ~5,000 each with virtual nodes

        ring.add("n5");
        long moved = keys.stream().filter(k -> !ring.nodeFor(k).equals(before.get(k))).count();
        double fraction = (double) moved / keys.size();
        assertThat(fraction).isBetween(0.12, 0.28);     // ~1/5 = 20 %  (hash-mod would move ~80 %, see module 08)

        assertThat(ring.replicasFor("acct-42", 3)).hasSize(3).doesNotHaveDuplicates();
        ring.remove("n5");
        assertThat(keys.stream().allMatch(k -> ring.nodeFor(k).equals(before.get(k)))).isTrue(); // removal is symmetric
    }

    static class MutableClock extends Clock {
        final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2025-01-01T00:00:00Z"));
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId z) { return this; }
        @Override public Instant instant() { return now.get(); }
        void advance(Duration d) { now.updateAndGet(i -> i.plus(d)); }
    }

    @Test
    void tokenBucketAllowsBurstThenRefillsAtSteadyRate() {
        MutableClock clock = new MutableClock();
        var limiter = new TokenBucketRateLimiter(10, 5, clock);   // burst 10, 5 req/s sustained

        int allowed = 0;
        for (int i = 0; i < 15; i++) if (limiter.tryAcquire("client-1")) allowed++;
        assertThat(allowed).isEqualTo(10);                        // burst = capacity, the rest throttled (429)
        assertThat(limiter.tryAcquire("client-2")).isTrue();      // independent bucket per key

        clock.advance(Duration.ofMillis(400));                    // 0.4 s * 5/s = 2 tokens
        assertThat(limiter.tryAcquire("client-1")).isTrue();
        assertThat(limiter.tryAcquire("client-1")).isTrue();
        assertThat(limiter.tryAcquire("client-1")).isFalse();

        clock.advance(Duration.ofSeconds(60));
        assertThat(limiter.availableTokens("client-1")).isEqualTo(10.0); // never above capacity
    }

    @Test
    void failureInjection_clockSteppingBackwardsNeverDrainsTheBucket() {
        // Regression: a negative elapsed time (NTP step back) produced a negative refill, pushing tokens below zero and
        // locking the key out until wall-clock time caught up again.
        MutableClock clock = new MutableClock();
        var limiter = new TokenBucketRateLimiter(10, 5, clock);
        assertThat(limiter.tryAcquire("client")).isTrue();                 // 9 left
        clock.advance(Duration.ofSeconds(-30));                             // clock steps back 30 s
        assertThat(limiter.availableTokens("client")).isEqualTo(9.0);
        assertThat(limiter.tryAcquire("client")).isTrue();
        assertThat(limiter.availableTokens("client")).isEqualTo(8.0);
    }

    @Test
    void idleFullBucketsAreEvictedSoMemoryIsBoundedByActiveKeys() {
        MutableClock clock = new MutableClock();
        var limiter = new TokenBucketRateLimiter(10, 5, clock);             // empty -> full takes 2 s
        for (int i = 0; i < 1_000; i++) limiter.tryAcquire("api-key-" + i);
        for (int i = 0; i < 10; i++) limiter.tryAcquire("busy");            // drained
        assertThat(limiter.trackedKeys()).isEqualTo(1_001);

        clock.advance(Duration.ofMillis(300));                              // one-shot keys are full again; "busy" is not
        assertThat(limiter.evictFullBuckets()).isEqualTo(1_000);
        assertThat(limiter.trackedKeys()).isEqualTo(1);
        assertThat(limiter.availableTokens("api-key-7")).isEqualTo(10.0);   // evicted == full: behaviour unchanged
        assertThat(limiter.tryAcquire("busy")).isTrue();                    // 1.5 tokens refilled
        assertThat(limiter.tryAcquire("busy")).isFalse();
    }

    @Test
    void rejectsNonsenseConfiguration() {
        MutableClock clock = new MutableClock();
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new TokenBucketRateLimiter(0, 5, clock)).isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new TokenBucketRateLimiter(10, 0, clock)).isInstanceOf(IllegalArgumentException.class);
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> new TokenBucketRateLimiter(10, Double.NaN, clock)).isInstanceOf(IllegalArgumentException.class);
    }
}
