package com.fintech.resilience;

import com.fintech.resilience.p02_shedding.LoadShedder;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class LoadSheddingTest {

    @Test
    void excessLoadIsRejectedImmediatelyAndLowPriorityGoesFirst() throws Exception {
        LoadShedder shedder = new LoadShedder(4, 2);     // 4 total, LOW priority only while < 2 in flight
        CountDownLatch release = new CountDownLatch(1), occupied = new CountDownLatch(3);
        ExecutorService pool = Executors.newCachedThreadPool();
        List<Future<?>> busy = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            busy.add(pool.submit(() -> shedder.execute(LoadShedder.Priority.HIGH, () -> { occupied.countDown(); await(release); return null; })));
        }
        assertThat(occupied.await(5, TimeUnit.SECONDS)).isTrue();
        assertThat(shedder.inFlight()).isEqualTo(3);

        // 3 of 4 slots busy: a report request is shed (above the LOW limit) but a payment still gets in.
        assertThatThrownBy(() -> shedder.execute(LoadShedder.Priority.LOW, () -> "report")).isInstanceOf(LoadShedder.SheddedException.class);
        assertThat(shedder.execute(LoadShedder.Priority.HIGH, () -> "payment")).isEqualTo("payment");

        // Fill the last slot: now even HIGH is shed, instantly, without queueing.
        CountDownLatch lastSlotTaken = new CountDownLatch(1);
        busy.add(pool.submit(() -> shedder.execute(LoadShedder.Priority.HIGH, () -> { lastSlotTaken.countDown(); await(release); return null; })));
        assertThat(lastSlotTaken.await(5, TimeUnit.SECONDS)).isTrue();   // was Thread.sleep(100): flaky if the thread started late
        long start = System.nanoTime();
        assertThatThrownBy(() -> shedder.execute(LoadShedder.Priority.HIGH, () -> "payment")).isInstanceOf(LoadShedder.SheddedException.class);
        assertThat((System.nanoTime() - start) / 1_000_000).isLessThan(250);   // rejection is immediate; bound is generous for slow CI

        release.countDown();
        for (Future<?> f : busy) f.get(5, TimeUnit.SECONDS);
        pool.shutdown();
        assertThat(shedder.inFlight()).isZero();
        assertThat(shedder.shedCount()).isEqualTo(2);
    }

    @Test
    void underNormalLoadNothingIsShed() {
        LoadShedder shedder = new LoadShedder(10, 8);
        AtomicInteger ok = new AtomicInteger();
        for (int i = 0; i < 100; i++) shedder.execute(i % 2 == 0 ? LoadShedder.Priority.LOW : LoadShedder.Priority.HIGH, ok::incrementAndGet);
        assertThat(ok.get()).isEqualTo(100);
        assertThat(shedder.shedCount()).isZero();
    }

    private static void await(CountDownLatch l) { try { l.await(5, TimeUnit.SECONDS); } catch (InterruptedException e) { Thread.currentThread().interrupt(); } }
}
