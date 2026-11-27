package com.fintech.scaling.p02_replica;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.LazyConnectionDataSourceProxy;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.stereotype.Component;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.DefaultTransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Self-contained primary + replica (two H2 databases) with asynchronous replication after a configurable lag,
 * wired through {@link ReplicaRoutingDataSource}. Lets the tests show stale reads, read-your-writes, and
 * replica failover without any external infrastructure.
 */
@Component
public class ReplicatedBalanceStore {

    private final JdbcTemplate primary;
    private final JdbcTemplate replica;
    private final JdbcTemplate routed;
    private final ReplicaRoutingDataSource routing;
    private final TransactionTemplate writeTx;
    private final TransactionTemplate readOnlyTx;
    private final ReadYourWritesGuard guard;
    private final AtomicBoolean replicaHealthy = new AtomicBoolean(true);
    private final ScheduledExecutorService replicator = Executors.newSingleThreadScheduledExecutor(r -> new Thread(r, "replication"));
    private final long lagMs;

    public ReplicatedBalanceStore(@Value("${fintech.replica.lag-ms:300}") long lagMs,
                                  @Value("${fintech.replica.read-your-writes-window-ms:1000}") long rywWindowMs,
                                  Clock clock) {
        this.lagMs = lagMs;
        DataSource primaryDs = h2("primary");
        DataSource replicaDs = h2("replica");
        this.primary = new JdbcTemplate(primaryDs);
        this.replica = new JdbcTemplate(replicaDs);
        for (JdbcTemplate j : new JdbcTemplate[]{primary, replica}) {
            j.execute("create table balances (account_id varchar(64) primary key, balance numeric(19,4) not null, version bigint not null)");
        }
        this.guard = new ReadYourWritesGuard(Duration.ofMillis(rywWindowMs), clock);
        this.routing = new ReplicaRoutingDataSource(guard::mustReadFromPrimary, replicaHealthy::get);
        routing.setTargetDataSources(Map.of(ReplicaRoutingDataSource.Target.PRIMARY, primaryDs, ReplicaRoutingDataSource.Target.REPLICA, replicaDs));
        routing.setDefaultTargetDataSource(primaryDs);
        routing.afterPropertiesSet();
        // Without this proxy the transaction manager grabs a connection before the read-only flag is set -> always primary.
        DataSource lazy = new LazyConnectionDataSourceProxy(routing);
        this.routed = new JdbcTemplate(lazy);

        var txm = new DataSourceTransactionManager(lazy);
        this.writeTx = new TransactionTemplate(txm);
        var ro = new DefaultTransactionDefinition(TransactionDefinition.PROPAGATION_REQUIRED);
        ro.setReadOnly(true);
        this.readOnlyTx = new TransactionTemplate(txm, ro);
    }

    private static DataSource h2(String name) {
        return new SimpleDriverDataSource(new org.h2.Driver(), "jdbc:h2:mem:" + name + "_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1", "sa", "");
    }

    // ---- API

    public void upsert(String accountId, BigDecimal balance) {
        writeTx.executeWithoutResult(s -> {
            int n = routed.update("update balances set balance = ?, version = version + 1 where account_id = ?", balance, accountId);
            if (n == 0) routed.update("insert into balances(account_id, balance, version) values (?,?,1)", accountId, balance);
            guard.recordWrite();
        });
        // async replication: ship the row after lagMs (a stand-in for streaming replication apply delay)
        replicator.schedule(() -> replicate(accountId), lagMs, TimeUnit.MILLISECONDS);
    }

    /** Read-only transaction: goes to the replica unless the guard or health says otherwise. */
    public BigDecimal read(String accountId) {
        return readOnlyTx.execute(s -> routed.query("select balance from balances where account_id = ?",
                (rs, i) -> rs.getBigDecimal(1), accountId).stream().findFirst().orElse(null));
    }

    /** Where the last read on this thread actually went, as decided by the router (not re-computed). */
    public ReplicaRoutingDataSource.Target lastReadTarget() {
        return routing.lastTarget();
    }

    public ReadYourWritesGuard guard() { return guard; }
    public void setReplicaHealthy(boolean healthy) { replicaHealthy.set(healthy); }

    private void replicate(String accountId) {
        primary.query("select balance, version from balances where account_id = ?", rs -> {
            BigDecimal bal = rs.getBigDecimal(1);
            long ver = rs.getLong(2);
            int n = replica.update("update balances set balance = ?, version = ? where account_id = ? and version < ?", bal, ver, accountId, ver);
            if (n == 0 && replica.queryForObject("select count(*) from balances where account_id = ?", Integer.class, accountId) == 0) {
                replica.update("insert into balances(account_id, balance, version) values (?,?,?)", accountId, bal, ver);
            }
        }, accountId);
    }

    @PreDestroy
    void shutdown() { replicator.shutdownNow(); }
}
