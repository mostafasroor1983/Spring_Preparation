package com.fintech.scaling.p01_caching;

import org.springframework.cache.annotation.CacheEvict;
import org.springframework.cache.annotation.CachePut;
import org.springframework.cache.annotation.Cacheable;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Cache-aside with Spring Cache + Caffeine. {@code sync = true} collapses concurrent misses for the same key into
 * one loader call (cache stampede protection). TTL comes from the Caffeine spec (expireAfterWrite=2s).
 */
@Service
public class FxRateService {

    private final Map<String, BigDecimal> upstream = new ConcurrentHashMap<>(Map.of("EURUSD", new BigDecimal("1.0850"), "GBPUSD", new BigDecimal("1.2700")));
    private final AtomicInteger upstreamCalls = new AtomicInteger();
    private volatile long upstreamLatencyMs = 0;

    @Cacheable(value = "fx-rates", key = "#pair", sync = true)
    public BigDecimal rate(String pair) {
        upstreamCalls.incrementAndGet();
        if (upstreamLatencyMs > 0) sleep(upstreamLatencyMs);
        BigDecimal r = upstream.get(pair);
        if (r == null) throw new IllegalArgumentException("unknown pair " + pair); // exceptions are not cached
        return r;
    }

    /** Write-through: update source and cache together (avoids a window of stale reads after a change). */
    @CachePut(value = "fx-rates", key = "#pair")
    public BigDecimal publish(String pair, BigDecimal rate) {
        upstream.put(pair, rate);
        return rate;
    }

    @CacheEvict(value = "fx-rates", allEntries = true)
    public void invalidateAll() {}

    public int upstreamCalls() { return upstreamCalls.get(); }
    public void resetCounters() { upstreamCalls.set(0); }
    public void setUpstreamLatencyMs(long ms) { this.upstreamLatencyMs = ms; }

    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
}
