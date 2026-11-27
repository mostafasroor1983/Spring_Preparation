package com.fintech.concurrency;

import com.fintech.concurrency.p02_transfer.Account;
import com.fintech.concurrency.p02_transfer.TransferService;
import org.junit.jupiter.api.Test;

import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.math.BigDecimal;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

class DeadlockSafeTransferTest {

    final TransferService transfers = new TransferService();

    @Test
    void failureInjection_naiveLockingDeadlocksAndTheJvmCanDetectIt() throws Exception {
        Account a = new Account(1, new BigDecimal("100")), b = new Account(2, new BigDecimal("100"));
        CyclicBarrier bothHoldFirstLock = new CyclicBarrier(2);
        Runnable rendezvous = () -> { try { bothHoldFirstLock.await(5, TimeUnit.SECONDS); } catch (Exception e) { throw new IllegalStateException(e); } };

        Thread t1 = new Thread(() -> { try { transfers.naive(a, b, BigDecimal.ONE, rendezvous); } catch (InterruptedException ignored) { } }, "a-to-b");
        Thread t2 = new Thread(() -> { try { transfers.naive(b, a, BigDecimal.ONE, rendezvous); } catch (InterruptedException ignored) { } }, "b-to-a");
        t1.start();
        t2.start();

        ThreadMXBean mx = ManagementFactory.getThreadMXBean();
        long[] deadlocked = null;
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (deadlocked == null && System.nanoTime() < deadline) {
            deadlocked = mx.findDeadlockedThreads();          // what a watchdog / jstack does
            Thread.sleep(50);
        }
        assertThat(deadlocked).isNotNull().hasSize(2);

        t1.interrupt();                                      // lockInterruptibly lets us recover; synchronized would not
        t2.interrupt();
        t1.join(2_000);
        t2.join(2_000);
        assertThat(a.balance().add(b.balance())).isEqualByComparingTo("200");   // nothing was moved half-way
    }

    @Test
    void orderedLockingNeverDeadlocksAndConservesMoney() throws Exception {
        int n = 10;
        List<Account> accounts = new ArrayList<>();
        for (int i = 0; i < n; i++) accounts.add(new Account(i, new BigDecimal("1000")));
        ExecutorService pool = Executors.newFixedThreadPool(16);
        AtomicInteger rejected = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int t = 0; t < 16; t++) {
            fs.add(pool.submit(() -> {
                ThreadLocalRandom r = ThreadLocalRandom.current();
                for (int i = 0; i < 20_000; i++) {
                    int x = r.nextInt(n), y = r.nextInt(n);
                    if (x == y) continue;
                    try {
                        transfers.ordered(accounts.get(x), accounts.get(y), BigDecimal.valueOf(r.nextInt(1, 50)));
                    } catch (IllegalStateException insufficient) {
                        rejected.incrementAndGet();
                    }
                }
            }));
        }
        for (Future<?> f : fs) f.get(60, TimeUnit.SECONDS);      // would hang (and time out) with naive locking
        pool.shutdown();
        BigDecimal total = accounts.stream().map(Account::balance).reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(total).isEqualByComparingTo("10000");          // conservation of money
        assertThat(accounts).allSatisfy(acc -> assertThat(acc.balance().signum()).isGreaterThanOrEqualTo(0)); // no overdraft
    }

    @Test
    void tryLockWithBackoffCompletesOppositeDirectionTransfers() throws Exception {
        Account a = new Account(1, new BigDecimal("10000")), b = new Account(2, new BigDecimal("10000"));
        ExecutorService pool = Executors.newFixedThreadPool(2);
        Callable<Integer> ab = () -> { int ok = 0; for (int i = 0; i < 2_000; i++) if (transfers.tryLockWithBackoff(a, b, BigDecimal.ONE, 1_000)) ok++; return ok; };
        Callable<Integer> ba = () -> { int ok = 0; for (int i = 0; i < 2_000; i++) if (transfers.tryLockWithBackoff(b, a, BigDecimal.ONE, 1_000)) ok++; return ok; };
        Future<Integer> f1 = pool.submit(ab), f2 = pool.submit(ba);
        assertThat(f1.get(60, TimeUnit.SECONDS)).isEqualTo(2_000);
        assertThat(f2.get(60, TimeUnit.SECONDS)).isEqualTo(2_000);
        pool.shutdown();
        assertThat(a.balance()).isEqualByComparingTo("10000");
        assertThat(b.balance()).isEqualByComparingTo("10000");
    }
}
