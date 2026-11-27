package com.fintech.coordination;

import com.fintech.coordination.p02_leader.LeaseLeaderElector;
import com.fintech.coordination.p03_shedlock.SettlementBatchJob;
import net.javacrumbs.shedlock.core.DefaultLockingTaskExecutor;
import net.javacrumbs.shedlock.core.LockConfiguration;
import net.javacrumbs.shedlock.core.LockProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class LeaderElectionAndShedLockTest {

    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired LockProvider lockProvider;
    @Autowired SettlementBatchJob job;

    static class MutableClock extends Clock {
        final AtomicReference<Instant> now = new AtomicReference<>(Instant.parse("2025-01-01T00:00:00Z"));
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId z) { return this; }
        @Override public Instant instant() { return now.get(); }
        void advance(Duration d) { now.updateAndGet(i -> i.plus(d)); }
    }

    @Test
    void exactlyOneLeaderAndTakeoverAfterLeaseExpiryWithHigherFence() {
        MutableClock clock = new MutableClock();
        String election = "settlement-leader-" + UUID.randomUUID();
        var node1 = new LeaseLeaderElector(jdbc, tx, clock, election, "node-1", Duration.ofSeconds(3));
        var node2 = new LeaseLeaderElector(jdbc, tx, clock, election, "node-2", Duration.ofSeconds(3));

        assertThat(node1.tryAcquireOrRenew()).hasValue(1);
        assertThat(node2.tryAcquireOrRenew()).isEmpty();
        assertThat(node1.isLeader()).isTrue();
        assertThat(node2.isLeader()).isFalse();

        clock.advance(Duration.ofSeconds(2));
        assertThat(node1.tryAcquireOrRenew()).hasValue(1);         // heartbeat keeps the lease, same fence
        clock.advance(Duration.ofSeconds(2));
        assertThat(node2.tryAcquireOrRenew()).isEmpty();           // lease renewed at t=2 until t=5; now t=4

        // Failure injection: node-1 stops heartbeating (crash / partition).
        clock.advance(Duration.ofSeconds(2));                      // t=6 > expiry
        assertThat(node2.tryAcquireOrRenew()).hasValue(2);         // takeover with a higher fence
        assertThat(node1.tryAcquireOrRenew()).isEmpty();           // the old leader comes back and is told "no"
        assertThat(node1.isLeader()).isFalse();
        assertThat(node2.fence()).isEqualTo(2);                    // consumers can discard anything fenced with 1

        node2.resign();
        assertThat(node2.isLeader()).isFalse();
        assertThat(node1.tryAcquireOrRenew()).hasValue(3);         // immediate takeover after resign, fence keeps increasing
    }

    @Test
    void shedLockRunsTheJobOnOnlyOneInstanceAtATime() throws Exception {
        int instances = 4;
        ExecutorService pool = Executors.newFixedThreadPool(instances);
        CountDownLatch go = new CountDownLatch(1);
        int before = job.runs();
        String lockName = "settlement-batch-" + UUID.randomUUID();
        for (int i = 0; i < instances; i++) {
            pool.submit(() -> {
                go.await();
                // Each "instance" has its own scheduler but shares the DB lock table.
                new DefaultLockingTaskExecutor(lockProvider).executeWithLock((Runnable) job::run,
                        new LockConfiguration(Instant.now(), lockName, Duration.ofMinutes(10), Duration.ofSeconds(1)));
                return null;
            });
        }
        go.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();
        assertThat(job.runs() - before).isEqualTo(1);               // three instances skipped
        assertThat(jdbc.queryForObject("select count(*) from shedlock where name = ?", Integer.class, lockName)).isEqualTo(1);
    }
}
