package com.fintech.problems.p20_snowflake_ids;

import org.junit.jupiter.api.Test;

import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class SnowflakeIdGeneratorTest {

    @Test
    void uniqueAndMonotonicUnderConcurrency() throws Exception {
        var gen = new SnowflakeIdGenerator(7, System::currentTimeMillis);
        Set<Long> ids = ConcurrentHashMap.newKeySet();
        ExecutorService pool = Executors.newFixedThreadPool(8);
        List<Future<List<Long>>> fs = new ArrayList<>();
        for (int t = 0; t < 8; t++) fs.add(pool.submit(() -> { List<Long> mine = new ArrayList<>(); for (int i = 0; i < 50_000; i++) mine.add(gen.next()); return mine; }));
        for (var f : fs) {
            List<Long> mine = f.get(30, TimeUnit.SECONDS);
            for (int i = 1; i < mine.size(); i++) assertThat(mine.get(i)).isGreaterThan(mine.get(i - 1)); // per-thread order
            ids.addAll(mine);
        }
        pool.shutdown();
        assertThat(ids).hasSize(400_000);
    }

    @Test
    void decodesItsFieldsAndDifferentNodesNeverCollide() {
        long fixed = SnowflakeIdGenerator.EPOCH + 123_456;
        var a = new SnowflakeIdGenerator(1, () -> fixed);
        var b = new SnowflakeIdGenerator(2, () -> fixed);
        long ida = a.next(), idb = b.next();
        assertThat(ida).isNotEqualTo(idb);
        assertThat(SnowflakeIdGenerator.decode(ida)).isEqualTo(new SnowflakeIdGenerator.Decoded(fixed, 1, 0));
        assertThat(SnowflakeIdGenerator.decode(a.next()).sequence()).isEqualTo(1);
        assertThatThrownBy(() -> new SnowflakeIdGenerator(1024, System::currentTimeMillis)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void sequenceOverflowWaitsForTheNextMillisecond() {
        AtomicLong now = new AtomicLong(SnowflakeIdGenerator.EPOCH + 1_000);
        AtomicLong calls = new AtomicLong();
        var gen = new SnowflakeIdGenerator(3, () -> { if (calls.incrementAndGet() > 4097) now.set(SnowflakeIdGenerator.EPOCH + 1_001); return now.get(); });
        long last = 0;
        for (int i = 0; i < 4097; i++) last = gen.next();
        assertThat(SnowflakeIdGenerator.decode(last)).isEqualTo(new SnowflakeIdGenerator.Decoded(SnowflakeIdGenerator.EPOCH + 1_001, 3, 0));
    }

    @Test
    void failureInjection_clockJumpsBackwards() {
        AtomicLong now = new AtomicLong(SnowflakeIdGenerator.EPOCH + 10_000);
        var gen = new SnowflakeIdGenerator(1, now::get);
        gen.next();
        now.set(SnowflakeIdGenerator.EPOCH + 9_000);                         // NTP step of -1 s
        assertThatThrownBy(gen::next).hasMessageContaining("backwards");
    }
}
