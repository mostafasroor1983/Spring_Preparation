package com.fintech.coordination;

import com.fintech.coordination.p01_lock.FencedStorage;
import com.fintech.coordination.p01_lock.RedisLockStore;
import com.fintech.coordination.p05_ratelimit.RedisTokenBucket;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.testcontainers.containers.GenericContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Real Redis via Testcontainers: mvn test -pl 11-coordination -Ptestcontainers */
@Tag("docker")
@Testcontainers
class RedisCoordinationTest {

    @Container
    static final GenericContainer<?> REDIS = new GenericContainer<>("redis:7.2-alpine").withExposedPorts(6379);

    static StringRedisTemplate template() {
        var cf = new LettuceConnectionFactory(REDIS.getHost(), REDIS.getMappedPort(6379));
        cf.afterPropertiesSet();
        var t = new StringRedisTemplate(cf);
        t.afterPropertiesSet();
        return t;
    }

    @Test
    void redisLockWithFencingTokens() throws Exception {
        var locks = new RedisLockStore(template());
        var storage = new FencedStorage();
        String key = "k-" + UUID.randomUUID();

        long a = locks.tryAcquire(key, "A", Duration.ofMillis(500)).orElseThrow();
        assertThat(locks.tryAcquire(key, "B", Duration.ofMillis(500))).isEmpty();
        assertThat(locks.release(key, "B")).isFalse();

        Thread.sleep(700);                                        // A's lock expires while A is "paused"
        long b = locks.tryAcquire(key, "B", Duration.ofSeconds(5)).orElseThrow();
        assertThat(b).isGreaterThan(a);
        storage.write(key, b, "B");
        assertThatThrownBy(() -> storage.write(key, a, "A")).isInstanceOf(FencedStorage.StaleTokenException.class);
        assertThat(locks.release(key, "B")).isTrue();
    }

    @Test
    void redisTokenBucketIsSharedAcrossInstances() {
        var instance1 = new RedisTokenBucket(template(), 5, 1);
        var instance2 = new RedisTokenBucket(template(), 5, 1);
        String key = "client-" + UUID.randomUUID();
        int allowed = 0;
        for (int i = 0; i < 4; i++) if (instance1.tryAcquire(key)) allowed++;
        for (int i = 0; i < 4; i++) if (instance2.tryAcquire(key)) allowed++;
        assertThat(allowed).isEqualTo(5);                        // one shared bucket, not 5 per instance
    }
}
