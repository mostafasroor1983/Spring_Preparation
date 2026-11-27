package com.fintech.coordination.p01_lock;

import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.util.List;
import java.util.OptionalLong;

/**
 * Redis implementation. Every operation is a single Lua script so check-and-act is atomic on the server:
 * <ul>
 *   <li>acquire: SET key owner NX PX ttl, and on success INCR the fence counter and return it</li>
 *   <li>renew/release: only if GET key == owner</li>
 * </ul>
 * Single-node Redis: lock safety depends on Redis durability/failover (a failover can lose the lock => fencing).
 */
public class RedisLockStore implements LockStore {

    private static final DefaultRedisScript<Long> ACQUIRE = new DefaultRedisScript<>("""
            if redis.call('SET', KEYS[1], ARGV[1], 'NX', 'PX', ARGV[2]) then
              return redis.call('INCR', KEYS[2])
            end
            return nil
            """, Long.class);

    private static final DefaultRedisScript<Long> RENEW = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
              return redis.call('PEXPIRE', KEYS[1], ARGV[2])
            end
            return 0
            """, Long.class);

    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) == ARGV[1] then
              return redis.call('DEL', KEYS[1])
            end
            return 0
            """, Long.class);

    private final StringRedisTemplate redis;

    public RedisLockStore(StringRedisTemplate redis) { this.redis = redis; }

    @Override
    public OptionalLong tryAcquire(String key, String owner, Duration ttl) {
        Long token = redis.execute(ACQUIRE, List.of("lock:" + key, "lock-fence:" + key), owner, String.valueOf(ttl.toMillis()));
        return token == null ? OptionalLong.empty() : OptionalLong.of(token);
    }

    @Override
    public boolean renew(String key, String owner, Duration ttl) {
        Long r = redis.execute(RENEW, List.of("lock:" + key), owner, String.valueOf(ttl.toMillis()));
        return r != null && r == 1;
    }

    @Override
    public boolean release(String key, String owner) {
        Long r = redis.execute(RELEASE, List.of("lock:" + key), owner);
        return r != null && r == 1;
    }
}
