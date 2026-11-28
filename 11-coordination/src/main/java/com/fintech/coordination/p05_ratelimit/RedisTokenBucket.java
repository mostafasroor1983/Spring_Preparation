package com.fintech.coordination.p05_ratelimit;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.util.List;

/**
 * Distributed token bucket: the same algorithm as a Lua script so all app instances share one bucket per key.
 * Using Redis server time (TIME) avoids clock skew between instances. Keys expire when idle.
 */
public class RedisTokenBucket {

    private static final DefaultRedisScript<Long> TAKE = new DefaultRedisScript<>("""
            local capacity = tonumber(ARGV[1])
            local refill = tonumber(ARGV[2])            -- tokens per second
            local t = redis.call('TIME')
            local now = tonumber(t[1]) * 1000 + math.floor(tonumber(t[2]) / 1000)
            local b = redis.call('HMGET', KEYS[1], 'tokens', 'ts')
            local tokens = tonumber(b[1]); local ts = tonumber(b[2])
            if tokens == nil then tokens = capacity; ts = now end
            tokens = math.min(capacity, tokens + math.max(0, now - ts) / 1000 * refill)   -- clock stepped back (failover): no drain
            if now < ts then now = ts end                                                 -- never move ts backwards
            local allowed = 0
            if tokens >= 1 then tokens = tokens - 1; allowed = 1 end
            redis.call('HSET', KEYS[1], 'tokens', tokens, 'ts', now)
            redis.call('PEXPIRE', KEYS[1], math.ceil(capacity / refill * 1000) + 1000)
            return allowed
            """, Long.class);

    private final StringRedisTemplate redis;
    private final int capacity;
    private final double refillPerSecond;

    public RedisTokenBucket(StringRedisTemplate redis, int capacity, double refillPerSecond) {
        this.redis = redis; this.capacity = capacity; this.refillPerSecond = refillPerSecond;
    }

    public boolean tryAcquire(String key) {
        Long r = redis.execute(TAKE, List.of("ratelimit:" + key), String.valueOf(capacity), String.valueOf(refillPerSecond));
        return r != null && r == 1;
    }
}
