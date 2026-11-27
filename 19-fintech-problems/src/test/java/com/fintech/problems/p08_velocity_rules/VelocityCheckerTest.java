package com.fintech.problems.p08_velocity_rules;

import com.fintech.problems.MutableClock;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class VelocityCheckerTest {

    final MutableClock clock = new MutableClock(Instant.parse("2025-01-01T00:00:00Z"));
    final VelocityChecker v = new VelocityChecker(3, new BigDecimal("500.00"), Duration.ofMinutes(10), clock);

    @Test
    void countLimitThenWindowSlides() {
        for (int i = 0; i < 3; i++) assertThat(v.check("card-1", BigDecimal.TEN).allowed()).isTrue();
        assertThat(v.check("card-1", BigDecimal.TEN).reason()).isEqualTo("COUNT_EXCEEDED");
        assertThat(v.check("card-2", BigDecimal.TEN).allowed()).isTrue();             // other cards unaffected
        clock.advance(Duration.ofMinutes(10));
        assertThat(v.check("card-1", BigDecimal.TEN).allowed()).isTrue();             // old events expired
    }

    @Test
    void amountLimitAndDeclinesDoNotConsumeBudget() {
        assertThat(v.check("c", new BigDecimal("400.00")).allowed()).isTrue();
        assertThat(v.check("c", new BigDecimal("100.01")).reason()).isEqualTo("AMOUNT_EXCEEDED");
        assertThat(v.check("c", new BigDecimal("100.00")).allowed()).isTrue();       // the declined attempt was not counted
    }

    @Test
    void concurrentBurstOnOneCardAllowsExactlyTheLimit() throws Exception {
        VelocityChecker burst = new VelocityChecker(5, new BigDecimal("1000000"), Duration.ofMinutes(1), clock);
        ExecutorService pool = Executors.newFixedThreadPool(16);
        AtomicInteger allowed = new AtomicInteger();
        CountDownLatch go = new CountDownLatch(1);
        for (int i = 0; i < 100; i++) pool.submit(() -> { go.await(); if (burst.check("hot", BigDecimal.ONE).allowed()) allowed.incrementAndGet(); return null; });
        go.countDown();
        pool.shutdown();
        pool.awaitTermination(10, TimeUnit.SECONDS);
        assertThat(allowed.get()).isEqualTo(5);                                       // card-testing attack contained
    }
}
