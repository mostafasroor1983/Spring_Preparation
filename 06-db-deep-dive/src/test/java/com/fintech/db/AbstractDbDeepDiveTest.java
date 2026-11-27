package com.fintech.db;

import com.fintech.db.p04_chaos.ChaosDataSource;
import com.fintech.db.p01_domain.Account;
import com.fintech.db.p01_domain.Customer;
import com.fintech.db.p01_domain.WorkItem;
import com.fintech.db.p02_repo.AccountRepository;
import com.fintech.db.p02_repo.CustomerRepository;
import com.fintech.db.p02_repo.WorkItemRepository;
import com.fintech.db.p03_service.*;
import com.zaxxer.hikari.HikariDataSource;
import jakarta.persistence.EntityManagerFactory;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionSystemException;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.SQLTransientConnectionException;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static com.fintech.db.p03_service.IsolationDemoService.await;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The same scenarios run against H2 (default) and PostgreSQL (-Ptestcontainers). Every test creates its own rows,
 * so ordering does not matter. Concurrency is driven with latches, never with sleeps where avoidable.
 */
@ActiveProfiles("test")
abstract class AbstractDbDeepDiveTest {

    @Autowired DataSource dataSource;
    @Autowired AccountRepository accounts;
    @Autowired CustomerRepository customers;
    @Autowired WorkItemRepository workItems;
    @Autowired TransferService transfers;
    @Autowired RetryingTransferService retrying;
    @Autowired WorkQueueService queue;
    @Autowired IsolationDemoService iso;
    @Autowired ConnectionProbeService probe;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManagerFactory emf;

    private final ExecutorService pool = Executors.newCachedThreadPool();

    @AfterEach
    void tearDown() throws Exception {
        chaos().reset();
        pool.shutdownNow();
        pool.awaitTermination(5, TimeUnit.SECONDS);
    }

    // ---------------------------------------------------------------- HikariCP

    @Test
    void hikariPoolExhaustionFailsFastAfterConnectionTimeout() throws Exception {
        HikariDataSource hikari = dataSource.unwrap(HikariDataSource.class);
        int max = hikari.getMaximumPoolSize();
        List<Connection> held = new ArrayList<>();
        try {
            for (int i = 0; i < max; i++) held.add(hikari.getConnection());
            assertThat(hikari.getHikariPoolMXBean().getActiveConnections()).isEqualTo(max);

            long start = System.nanoTime();
            assertThatThrownBy(hikari::getConnection).isInstanceOf(SQLTransientConnectionException.class);
            long waitedMs = (System.nanoTime() - start) / 1_000_000;
            assertThat(waitedMs).isBetween(hikari.getConnectionTimeout() - 100, hikari.getConnectionTimeout() + 1500);
        } finally {
            for (Connection c : held) c.close();
        }
        assertThat(hikari.getHikariPoolMXBean().getActiveConnections()).isZero();
    }

    @Test
    void requiresNewBorrowsASecondConnectionWhileTheOuterOneIsSuspended() {
        int[] active = probe.activeInOuterThenInner();
        assertThat(active[0]).isEqualTo(1);
        assertThat(active[1]).isEqualTo(2); // sizing rule: pool >= threads x nesting depth, or REQUIRES_NEW deadlocks the pool
    }

    // ---------------------------------------------------------------- Isolation anomalies

    @Test
    void nonRepeatableReadHappensUnderReadCommittedButNotUnderRepeatableRead() throws Exception {
        long id = newAccount("ISO-NRR-" + UUID.randomUUID(), "100");

        BigDecimal[] rc = readTwiceWhileAnotherTxUpdates(TransactionDefinition.ISOLATION_READ_COMMITTED, id);
        assertThat(rc[0]).isEqualByComparingTo("100");
        assertThat(rc[1]).isEqualByComparingTo("150");   // second read sees the committed change: non-repeatable read

        long id2 = newAccount("ISO-RR-" + UUID.randomUUID(), "100");
        BigDecimal[] rr = readTwiceWhileAnotherTxUpdates(TransactionDefinition.ISOLATION_REPEATABLE_READ, id2);
        assertThat(rr[0]).isEqualByComparingTo("100");
        assertThat(rr[1]).isEqualByComparingTo("100");   // snapshot taken at first read
        assertThat(iso.balance(id2)).isEqualByComparingTo("150"); // but the other commit is real
    }

    private BigDecimal[] readTwiceWhileAnotherTxUpdates(int isolation, long id) throws Exception {
        CountDownLatch firstReadDone = new CountDownLatch(1);
        CountDownLatch otherCommitted = new CountDownLatch(1);
        Future<?> other = pool.submit(() -> {
            await(firstReadDone);
            iso.tx(TransactionDefinition.ISOLATION_READ_COMMITTED).executeWithoutResult(s -> iso.addToBalance(id, new BigDecimal("50")));
            otherCommitted.countDown();
        });
        BigDecimal[] reads = iso.tx(isolation).execute(s -> {
            BigDecimal first = iso.balance(id);
            firstReadDone.countDown();
            await(otherCommitted);
            return new BigDecimal[]{first, iso.balance(id)};
        });
        other.get(10, TimeUnit.SECONDS);
        return reads;
    }

    @Test
    void lostUpdateWithReadModifyWriteAndTwoFixes() throws Exception {
        // 1) Anomaly: both read 100, both write 100+10 => one increment lost.
        long lost = newAccount("LOST-" + UUID.randomUUID(), "100");
        runTwoInterleavedIncrements(lost, false);
        assertThat(iso.balance(lost)).isEqualByComparingTo("110");

        // 2) Fix A: SELECT ... FOR UPDATE serialises the read-modify-write.
        long locked = newAccount("LOCKED-" + UUID.randomUUID(), "100");
        runTwoInterleavedIncrements(locked, true);
        assertThat(iso.balance(locked)).isEqualByComparingTo("120");

        // 3) Fix B: atomic SQL (balance = balance + ?) never carries stale state.
        long atomic = newAccount("ATOMIC-" + UUID.randomUUID(), "100");
        Future<?> a = pool.submit(() -> iso.tx(TransactionDefinition.ISOLATION_READ_COMMITTED).executeWithoutResult(s -> iso.addToBalance(atomic, BigDecimal.TEN)));
        Future<?> b = pool.submit(() -> iso.tx(TransactionDefinition.ISOLATION_READ_COMMITTED).executeWithoutResult(s -> iso.addToBalance(atomic, BigDecimal.TEN)));
        a.get(10, TimeUnit.SECONDS); b.get(10, TimeUnit.SECONDS);
        assertThat(iso.balance(atomic)).isEqualByComparingTo("120");
        // Fix C is @Version (see optimisticConflicts...): the second writer fails instead of silently losing data.
    }

    /**
     * T1 reads, T2 reads, T1 writes+commits, T2 writes+commits.
     * Without a lock the interleaving is forced with latches (T1 writes only after T2 has read), so the lost update
     * happens every time. With FOR UPDATE, T2's read blocks until T1 commits, so T1 cannot wait for it: T1 just gives
     * T2 a head start, and the result (120) is correct whether or not T2 got there in time.
     */
    private void runTwoInterleavedIncrements(long id, boolean forUpdate) throws Exception {
        CountDownLatch t1Read = new CountDownLatch(1);
        CountDownLatch t2Started = new CountDownLatch(1);
        CountDownLatch t2Read = new CountDownLatch(1);
        Future<?> t1 = pool.submit(() -> iso.readModifyWrite(TransactionDefinition.ISOLATION_READ_COMMITTED, id, BigDecimal.TEN, forUpdate, () -> {
            t1Read.countDown();
            await(t2Started);
            if (forUpdate) sleep(300);   // T2 is (or soon will be) blocked on our row lock
            else await(t2Read);          // T2 has read the same stale value: the lost update is now certain
        }));
        Future<?> t2 = pool.submit(() -> {
            await(t1Read);
            t2Started.countDown();
            iso.readModifyWrite(TransactionDefinition.ISOLATION_READ_COMMITTED, id, BigDecimal.TEN, forUpdate, t2Read::countDown);
        });
        t1.get(15, TimeUnit.SECONDS);
        t2.get(15, TimeUnit.SECONDS);
    }

    // ---------------------------------------------------------------- Optimistic / pessimistic / SKIP LOCKED

    @Test
    void optimisticConflictsAreDetectedAndRetriedWithoutLosingMoney() throws Exception {
        long from = newAccount("OPT-FROM-" + UUID.randomUUID(), "1000");
        long to = newAccount("OPT-TO-" + UUID.randomUUID(), "0");

        // Deterministic conflict without retry:
        Account stale = tx.execute(s -> accounts.findById(from).orElseThrow());
        transfers.transferOptimistic(from, to, BigDecimal.ONE);
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> { stale.debit(BigDecimal.ONE); accounts.save(stale); }))
                .isInstanceOf(OptimisticLockingFailureException.class);

        // Contention with retry: 8 threads x 5 transfers of 1.00 on the same two rows.
        int threads = 8, perThread = 5;
        CountDownLatch go = new CountDownLatch(1);
        List<Future<?>> futures = new ArrayList<>();
        for (int t = 0; t < threads; t++) {
            futures.add(pool.submit(() -> {
                await(go);
                for (int i = 0; i < perThread; i++) retrying.transferWithRetry(from, to, BigDecimal.ONE, 50);
            }));
        }
        go.countDown();
        for (Future<?> f : futures) f.get(60, TimeUnit.SECONDS);

        BigDecimal fromBal = iso.balance(from), toBal = iso.balance(to);
        assertThat(fromBal.add(toBal)).isEqualByComparingTo("1000");               // money conserved
        assertThat(toBal).isEqualByComparingTo(String.valueOf(1 + threads * perThread)); // every transfer applied exactly once
        System.out.println("optimistic retries observed: " + retrying.retryCount());
    }

    @Test
    void pessimisticLockMakesTheSecondWriterWait() throws Exception {
        long id = newAccount("PESS-" + UUID.randomUUID(), "100");
        CountDownLatch locked = new CountDownLatch(1);
        long holdMs = 700;
        Future<?> holder = pool.submit(() -> tx.executeWithoutResult(s -> {
            accounts.lockById(id).orElseThrow();
            locked.countDown();
            sleep(holdMs);
        }));
        await(locked);
        long start = System.nanoTime();
        tx.executeWithoutResult(s -> accounts.lockById(id).orElseThrow().credit(BigDecimal.ONE));
        long waitedMs = (System.nanoTime() - start) / 1_000_000;
        holder.get(10, TimeUnit.SECONDS);
        assertThat(waitedMs).isGreaterThanOrEqualTo(holdMs - 150);
        assertThat(iso.balance(id)).isEqualByComparingTo("101");
    }

    @Test
    void skipLockedHandsDisjointBatchesToConcurrentWorkers() throws Exception {
        tx.executeWithoutResult(s -> workItems.deleteAll());
        tx.executeWithoutResult(s -> { for (int i = 0; i < 10; i++) workItems.save(new WorkItem("job-" + i)); });

        CountDownLatch w1Claimed = new CountDownLatch(1);
        CountDownLatch w2Done = new CountDownLatch(1);
        AtomicReference<List<Long>> ids1 = new AtomicReference<>(), ids2 = new AtomicReference<>();

        Future<?> w1 = pool.submit(() -> tx.executeWithoutResult(s -> {
            ids1.set(queue.claimBatch("worker-1", 5).stream().map(WorkItem::getId).toList());
            w1Claimed.countDown();
            await(w2Done); // keep the 5 rows locked while worker-2 runs
        }));
        await(w1Claimed);
        tx.executeWithoutResult(s -> ids2.set(queue.claimBatch("worker-2", 5).stream().map(WorkItem::getId).toList()));
        w2Done.countDown();
        w1.get(10, TimeUnit.SECONDS);

        assertThat(ids1.get()).hasSize(5);
        assertThat(ids2.get()).hasSize(5);
        assertThat(ids1.get()).doesNotContainAnyElementsOf(ids2.get());
        assertThat(workItems.findAll()).allMatch(w -> w.getStatus() == WorkItem.Status.CLAIMED);
    }

    // ---------------------------------------------------------------- N+1

    @Test
    void nPlusOneIsVisibleInStatisticsAndFixedByEntityGraph() {
        Statistics stats = emf.unwrap(SessionFactory.class).getStatistics();
        tx.executeWithoutResult(s -> {
            for (int c = 0; c < 5; c++) {
                Customer cust = customers.save(new Customer("cust-" + UUID.randomUUID()));
                for (int a = 0; a < 2; a++) accounts.save(new Account(cust, "N1-" + UUID.randomUUID(), BigDecimal.TEN));
            }
        });

        stats.clear();
        int naiveTotal = tx.execute(s -> customers.findAllNaive().stream().mapToInt(c -> c.getAccounts().size()).sum());
        long naiveQueries = stats.getPrepareStatementCount();

        stats.clear();
        int graphTotal = tx.execute(s -> customers.findAllWithAccounts().stream().mapToInt(c -> c.getAccounts().size()).sum());
        long graphQueries = stats.getPrepareStatementCount();

        assertThat(naiveTotal).isEqualTo(graphTotal);
        assertThat(naiveQueries).isGreaterThanOrEqualTo(1 + 5);   // 1 + N (N = customers in table)
        assertThat(graphQueries).isEqualTo(1);
    }

    // ---------------------------------------------------------------- Deadlocks

    @Test
    void deadlockIsDetectedAndExactlyOneTransactionLosesThenOrderedLockingAvoidsIt() throws Exception {
        long a = newAccount("DL-A-" + UUID.randomUUID(), "100");
        long b = newAccount("DL-B-" + UUID.randomUUID(), "100");

        CyclicBarrier bothHoldFirstLock = new CyclicBarrier(2);
        Runnable rendezvous = () -> { try { bothHoldFirstLock.await(10, TimeUnit.SECONDS); } catch (Exception e) { throw new IllegalStateException(e); } };
        Future<?> t1 = pool.submit(() -> iso.lockInOrder(a, b, rendezvous));
        Future<?> t2 = pool.submit(() -> iso.lockInOrder(b, a, rendezvous));

        AtomicInteger failures = new AtomicInteger();
        for (Future<?> f : List.of(t1, t2)) {
            try {
                f.get(30, TimeUnit.SECONDS);
            } catch (ExecutionException e) {
                assertThat(e.getCause()).isInstanceOf(DataAccessException.class); // DeadlockLoser / CannotAcquireLock / PessimisticLockingFailure
                failures.incrementAndGet();
            }
        }
        assertThat(failures.get()).isEqualTo(1);
        assertThat(iso.balance(a).add(iso.balance(b))).isEqualByComparingTo("200"); // loser rolled back fully

        // Same workload with a global lock order (min id first): no deadlock possible.
        CyclicBarrier again = new CyclicBarrier(2);
        Runnable rendezvous2 = () -> { try { again.await(10, TimeUnit.SECONDS); } catch (Exception e) { /* second thread arrives after first committed */ } };
        Future<?> o1 = pool.submit(() -> transfers.transferPessimisticOrdered(a, b, BigDecimal.ONE));
        Future<?> o2 = pool.submit(() -> transfers.transferPessimisticOrdered(b, a, BigDecimal.ONE));
        o1.get(30, TimeUnit.SECONDS); o2.get(30, TimeUnit.SECONDS);
        assertThat(iso.balance(a).add(iso.balance(b))).isEqualByComparingTo("200");
    }

    // ---------------------------------------------------------------- Failure injection

    @Test
    void failureInjection_connectionUnavailableAndCommitFailureLeaveNoPartialWrites() {
        long from = newAccount("CHAOS-FROM-" + UUID.randomUUID(), "100");
        long to = newAccount("CHAOS-TO-" + UUID.randomUUID(), "0");

        chaos().failOnGetConnection(true);
        assertThatThrownBy(() -> transfers.transferAtomicSql(from, to, BigDecimal.TEN)).isInstanceOf(CannotCreateTransactionException.class);
        chaos().reset();
        assertThat(iso.balance(from)).isEqualByComparingTo("100");

        chaos().failOnCommit(true);
        assertThatThrownBy(() -> transfers.transferAtomicSql(from, to, BigDecimal.TEN))
                .isInstanceOfAny(TransactionSystemException.class, org.springframework.dao.DataAccessResourceFailureException.class);
        // JpaTransactionManager translates SQLSTATE 08xxx on commit into DataAccessResourceFailureException;
        // DataSourceTransactionManager would raise TransactionSystemException. Catch TransactionException + DataAccessException.
        chaos().reset();
        assertThat(iso.balance(from)).isEqualByComparingTo("100"); // debit and credit both gone
        assertThat(iso.balance(to)).isEqualByComparingTo("0");
        // Interview point: a commit that fails with 08006 may or may not have been applied on the server (in-doubt).
        // Idempotency keys (module 07) make the retry safe either way.
    }

    // ---------------------------------------------------------------- helpers

    ChaosDataSource chaos() {
        return (ChaosDataSource) dataSource;
    }

    long newAccount(String number, String balance) {
        return tx.execute(s -> accounts.save(new Account(null, number, new BigDecimal(balance))).getId());
    }

    static void sleep(long ms) {
        try { Thread.sleep(ms); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }
}
