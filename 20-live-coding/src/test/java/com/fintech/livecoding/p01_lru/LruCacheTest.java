package com.fintech.livecoding.p01_lru;

import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LruCacheTest {

    @Test
    void evictsLeastRecentlyUsed() {
        var c = new LruCache<String, Integer>(2);
        c.put("a", 1);
        c.put("b", 2);
        assertThat(c.get("a")).contains(1);      // a is now most recent
        c.put("c", 3);                           // evicts b
        assertThat(c.get("b")).isEmpty();
        assertThat(c.get("a")).contains(1);
        assertThat(c.get("c")).contains(3);
        assertThat(c.evictions()).isEqualTo(1);
    }

    @Test
    void updateRefreshesRecencyWithoutGrowing() {
        var c = new LruCache<String, Integer>(2);
        c.put("a", 1);
        c.put("b", 2);
        c.put("a", 10);                          // update, a most recent
        c.put("c", 3);                           // evicts b
        assertThat(c.size()).isEqualTo(2);
        assertThat(c.get("a")).contains(10);
        assertThat(c.get("b")).isEmpty();
    }

    @Test
    void capacityOneAndInvalidCapacity() {
        var c = new LruCache<Integer, String>(1);
        c.put(1, "x");
        c.put(2, "y");
        assertThat(c.get(1)).isEmpty();
        assertThat(c.get(2)).contains("y");
        assertThatThrownBy(() -> new LruCache<>(0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void linkedHashMapVersionBehavesTheSame() {
        Map<String, Integer> m = LruCache.withLinkedHashMap(2);
        m.put("a", 1); m.put("b", 2); m.get("a"); m.put("c", 3);
        assertThat(m).containsOnlyKeys("a", "c");
    }

    @Test
    void synchronizedViewStaysConsistentUnderConcurrency() throws Exception {
        var c = LruCache.<Integer, Integer>synchronizedView(100);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        for (int t = 0; t < 8; t++) pool.submit(() -> { for (int i = 0; i < 20_000; i++) { int k = ThreadLocalRandom.current().nextInt(500); c.put(k, k); c.get(k); } });
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        assertThat(c.size()).isEqualTo(100);     // the unsynchronized version corrupts its list here
    }
}
