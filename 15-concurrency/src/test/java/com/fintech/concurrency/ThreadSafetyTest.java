package com.fintech.concurrency;

import com.fintech.concurrency.p01_safety.Counters;
import com.fintech.concurrency.p01_safety.DailyLimitTracker;
import com.fintech.concurrency.p01_safety.Money;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Currency;
import java.util.List;
import java.util.concurrent.*;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ThreadSafetyTest {

    static void hammer(int threads, int perThread, Runnable task) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch go = new CountDownLatch(1);
        for (int t = 0; t < threads; t++) pool.submit(() -> { go.await(); for (int i = 0; i < perThread; i++) task.run(); return null; });
        go.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
    }

    @Test
    void unsafeCounterLosesUpdatesOthersDoNot() throws Exception {
        int threads = 8, per = 200_000;
        List<Supplier<Counters.Counter>> correct = List.of(Counters.Synchronized::new, Counters.Atomic::new, Counters.Adder::new);
        for (Supplier<Counters.Counter> s : correct) {
            Counters.Counter c = s.get();
            hammer(threads, per, c::increment);
            assertThat(c.get()).as(c.getClass().getSimpleName()).isEqualTo((long) threads * per);
        }
        // The broken one almost always loses increments; retry a few times so the test is not flaky on a quiet machine.
        long expected = (long) threads * per, worst = expected;
        for (int attempt = 0; attempt < 5 && worst == expected; attempt++) {
            Counters.Counter unsafe = new Counters.Unsafe();
            hammer(threads, per, unsafe::increment);
            worst = Math.min(worst, unsafe.get());
        }
        assertThat(worst).isLessThan(expected);
    }

    @RepeatedTest(3)
    void failureInjection_checkThenActLetsCustomersExceedTheDailyLimit() throws Exception {
        BigDecimal limit = new BigDecimal("1000");
        var racy = new DailyLimitTracker.Racy(limit);
        var atomic = new DailyLimitTracker.Atomic(limit);
        hammer(16, 200, () -> { racy.trySpend("alice", BigDecimal.ONE); atomic.trySpend("alice", BigDecimal.ONE); });
        assertThat(atomic.spent("alice")).isEqualByComparingTo(limit);           // exactly at the limit, never above
        assertThat(racy.spent("alice")).isGreaterThanOrEqualTo(limit);           // usually ABOVE: money out the door
    }

    @Test
    void immutableMoneyIsSafeToShare() {
        Money a = new Money(new BigDecimal("10.00"), Currency.getInstance("EUR"));
        Money b = a.plus(new Money(new BigDecimal("0.50"), Currency.getInstance("EUR")));
        assertThat(a.toString()).isEqualTo("EUR 10.00");                         // unchanged
        assertThat(b.toString()).isEqualTo("EUR 10.50");
        assertThatThrownBy(() -> a.plus(new Money(BigDecimal.ONE, Currency.getInstance("USD")))).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new Money(new BigDecimal("1.005"), Currency.getInstance("EUR"))).isInstanceOf(ArithmeticException.class); // no silent rounding
    }

    @Test
    void concurrentHashMapMergeIsAtomicPerKey() throws Exception {
        ConcurrentHashMap<String, Long> perMerchant = new ConcurrentHashMap<>();
        hammer(8, 10_000, () -> perMerchant.merge("m-" + ThreadLocalRandom.current().nextInt(4), 1L, Long::sum));
        assertThat(perMerchant.values().stream().mapToLong(Long::longValue).sum()).isEqualTo(80_000);
    }
}
