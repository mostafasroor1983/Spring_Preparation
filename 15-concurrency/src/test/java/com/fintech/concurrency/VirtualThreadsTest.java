package com.fintech.concurrency;

import com.fintech.concurrency.p04_vthreads.VirtualThreads;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

class VirtualThreadsTest {

    @Test
    void tenThousandBlockingTasksFinishInAboutOneSleepOnVirtualThreads() throws Exception {
        assumeTrue(VirtualThreads.available(), "virtual threads need a Java 21+ runtime (repo compiles with --release 17)");
        AtomicInteger virtual = new AtomicInteger();
        long start = System.nanoTime();
        ExecutorService vts = VirtualThreads.perTaskExecutorOrFallback(1);   // ExecutorService is AutoCloseable only since Java 19
        try {
            List<Future<?>> fs = new ArrayList<>();
            for (int i = 0; i < 10_000; i++) {
                fs.add(vts.submit(() -> {
                    if (VirtualThreads.isVirtual(Thread.currentThread())) virtual.incrementAndGet();
                    Thread.sleep(200);          // blocking I/O stand-in: the carrier thread is released while parked
                    return null;
                }));
            }
            for (Future<?> f : fs) f.get();
        } finally {
            vts.shutdown();
        }
        long ms = (System.nanoTime() - start) / 1_000_000;
        assertThat(virtual.get()).isEqualTo(10_000);
        assertThat(ms).isLessThan(5_000);       // a 200-thread platform pool would need ~10 s
    }

    @Test
    void fallbackOnJava17IsABoundedPlatformPool() throws Exception {
        ExecutorService pool = VirtualThreads.perTaskExecutorOrFallback(4);
        try {
            boolean isVirtual = pool.submit(() -> VirtualThreads.isVirtual(Thread.currentThread())).get();
            assertThat(isVirtual).isEqualTo(VirtualThreads.available());
        } finally {
            pool.shutdown();
        }
    }
}
