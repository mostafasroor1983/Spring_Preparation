package com.fintech.livecoding.p02_hitcounter;

import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

class HitCounterTest {

    final AtomicLong now = new AtomicLong(1_000);
    final HitCounter c = new HitCounter(300, now::get);

    @Test
    void countsWithinTheWindowAndForgetsOlderHits() {
        c.hit(); c.hit();
        now.set(1_100);
        c.hit();
        assertThat(c.count()).isEqualTo(3);
        now.set(1_299);
        assertThat(c.count()).isEqualTo(3);          // second 1000 still inside [1000, 1299]
        now.set(1_300);
        assertThat(c.count()).isEqualTo(1);          // the two hits at 1000 expired
        now.set(1_400);
        assertThat(c.count()).isZero();
    }

    @Test
    void bucketReuseAfterAFullCycleResetsTheOldCount() {
        c.hit();                                      // bucket for 1000
        now.set(1_300);                               // same bucket index, new second
        c.hit();
        assertThat(c.count()).isEqualTo(1);
    }

    @Test
    void manyHitsInOneSecondUseConstantMemory() {
        for (int i = 0; i < 1_000_000; i++) c.hit();
        assertThat(c.count()).isEqualTo(1_000_000);
    }
}
