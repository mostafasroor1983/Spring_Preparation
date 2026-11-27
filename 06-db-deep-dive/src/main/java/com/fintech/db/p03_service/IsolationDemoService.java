package com.fintech.db.p03_service;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.concurrent.CountDownLatch;
import java.util.function.Consumer;

/** Low-level JDBC + TransactionTemplate so each step of an anomaly can be interleaved deterministically. */
@Service
public class IsolationDemoService {

    private final JdbcTemplate jdbc;
    private final PlatformTransactionManager txm;

    public IsolationDemoService(JdbcTemplate jdbc, PlatformTransactionManager txm) {
        this.jdbc = jdbc;
        this.txm = txm;
    }

    public TransactionTemplate tx(int isolation) {
        TransactionTemplate t = new TransactionTemplate(txm);
        t.setIsolationLevel(isolation);
        return t;
    }

    public BigDecimal balance(long id) {
        return jdbc.queryForObject("select balance from accounts where id = ?", BigDecimal.class, id);
    }

    public BigDecimal balanceForUpdate(long id) {
        return jdbc.queryForObject("select balance from accounts where id = ? for update", BigDecimal.class, id);
    }

    public void setBalance(long id, BigDecimal value) {
        jdbc.update("update accounts set balance = ?, version = version + 1 where id = ?", value, id);
    }

    public void addToBalance(long id, BigDecimal delta) {
        jdbc.update("update accounts set balance = balance + ?, version = version + 1 where id = ?", delta, id);
    }

    /**
     * Read-modify-write of {@code +delta} with a hook between read and write so the test can interleave
     * another writer. {@code readForUpdate=true} turns the read into {@code SELECT ... FOR UPDATE}.
     */
    public void readModifyWrite(int isolation, long id, BigDecimal delta, boolean readForUpdate, Runnable betweenReadAndWrite) {
        tx(isolation).executeWithoutResult(s -> {
            BigDecimal current = readForUpdate ? balanceForUpdate(id) : balance(id);
            betweenReadAndWrite.run();
            setBalance(id, current.add(delta));
        });
    }

    /** Lock rows in the given order inside one transaction; {@code afterFirstLock} lets tests build a cycle. */
    public void lockInOrder(long firstId, long secondId, Runnable afterFirstLock) {
        tx(TransactionDefinition.ISOLATION_DEFAULT).executeWithoutResult(s -> {
            balanceForUpdate(firstId);
            afterFirstLock.run();
            balanceForUpdate(secondId);
            addToBalance(firstId, BigDecimal.ONE.negate());
            addToBalance(secondId, BigDecimal.ONE);
        });
    }

    public static void await(CountDownLatch latch) {
        try {
            if (!latch.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new IllegalStateException("latch timeout");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }

    public static Consumer<CountDownLatch> countDown() { return CountDownLatch::countDown; }
}
