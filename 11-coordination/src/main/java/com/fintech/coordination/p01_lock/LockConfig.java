package com.fintech.coordination.p01_lock;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.data.redis.core.StringRedisTemplate;

import java.time.Clock;

@Configuration
public class LockConfig {

    @Bean Clock clock() { return Clock.systemUTC(); }

    /** Default for local/dev; swap to Redis with a profile. Lettuce connects lazily, so no Redis is needed to boot. */
    @Bean @Primary
    LockStore inMemoryLockStore(Clock clock) { return new InMemoryLockStore(clock); }

    @Bean
    LockStore redisLockStore(StringRedisTemplate redis) { return new RedisLockStore(redis); }
}
