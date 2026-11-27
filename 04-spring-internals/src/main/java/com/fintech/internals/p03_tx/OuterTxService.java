package com.fintech.internals.p03_tx;

import org.springframework.context.ApplicationEventPublisher;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceUtils;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Map;

@Service
public class OuterTxService {
    private final AuditRepository repo;
    private final InnerTxService inner;
    private final ApplicationEventPublisher events;
    private final JdbcTemplate jdbc;
    private final DataSource dataSource;

    public OuterTxService(AuditRepository repo, InnerTxService inner, ApplicationEventPublisher events,
                          JdbcTemplate jdbc, DataSource dataSource) {
        this.repo = repo;
        this.inner = inner;
        this.events = events;
        this.jdbc = jdbc;
        this.dataSource = dataSource;
    }

    @Transactional
    public void insertThenRuntimeException(String msg) {
        repo.insert(msg);
        throw new IllegalStateException("boom");
    }

    @Transactional
    public void insertThenCheckedException(String msg) throws Exception {
        repo.insert(msg);
        throw new Exception("checked boom");
    }

    @Transactional(rollbackFor = Exception.class)
    public void insertThenCheckedExceptionRollbackFor(String msg) throws Exception {
        repo.insert(msg);
        throw new Exception("checked boom");
    }

    /** Catching the inner exception does not help: the shared transaction is already marked rollback-only. */
    @Transactional
    public void outerSwallowsInnerRequiredFailure(String msg) {
        repo.insert(msg + "-outer");
        try {
            inner.requiredInsertAndFail(msg + "-inner");
        } catch (IllegalStateException ignored) {
            // swallowed, but commit will throw UnexpectedRollbackException
        }
    }

    @Transactional
    public void outerFailsAfterRequiresNew(String msg) {
        inner.requiresNewInsert(msg + "-requiresNew");
        repo.insert(msg + "-outer");
        throw new IllegalStateException("outer boom");
    }

    @Transactional
    public void outerSurvivesNestedFailure(String msg) {
        repo.insert(msg + "-outer");
        try {
            inner.nestedInsertAndFail(msg + "-nested");
        } catch (IllegalStateException ignored) {
            // savepoint rolled back; outer continues
        }
    }

    /** this.requiresNewInsertSelf(...) is a plain Java call: no new transaction, insert dies with the outer rollback. */
    @Transactional
    public void selfInvocationIgnoresRequiresNew(String msg) {
        requiresNewInsertSelf(msg + "-selfRequiresNew");
        throw new IllegalStateException("outer boom");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void requiresNewInsertSelf(String msg) {
        repo.insert(msg);
    }

    @Transactional(readOnly = true, isolation = Isolation.SERIALIZABLE)
    public Map<String, Object> readOnlySerializableFlags() throws SQLException {
        Connection c = DataSourceUtils.getConnection(dataSource);
        return Map.of(
                "readOnly", TransactionSynchronizationManager.isCurrentTransactionReadOnly(),
                "isolation", c.getTransactionIsolation(),
                "active", TransactionSynchronizationManager.isActualTransactionActive());
    }

    public Map<String, Object> noTransactionFlags() {
        return Map.of("active", TransactionSynchronizationManager.isActualTransactionActive(),
                "supports", inner.supportsHasTransaction());
    }

    @Transactional
    public void callNeverInsideTransaction() {
        inner.never();
    }

    @Transactional
    public boolean callNotSupportedInsideTransaction() {
        return inner.notSupportedHasTransaction();
    }

    @Transactional(timeout = 1)
    public void slowInsert(String msg) throws InterruptedException {
        Thread.sleep(1500);
        repo.insert(msg); // JdbcTemplate applies the remaining timeout to the statement -> TransactionTimedOutException
    }

    @Transactional
    public void insertAndPublish(String msg, boolean fail) {
        repo.insert(msg);
        events.publishEvent(new AuditCommittedEvent(msg));
        if (fail) throw new IllegalStateException("after publish");
    }

    @Transactional
    protected void protectedInsert(String msg) {
        repo.insert(msg + ":" + TransactionSynchronizationManager.isActualTransactionActive());
    }

    public void callProtected(String msg) {
        protectedInsert(msg); // self-invocation
    }

    public int countInNewTransactionViaTemplate(org.springframework.transaction.support.TransactionTemplate template) {
        return template.execute(status -> jdbc.queryForObject("select count(*) from audit_log", Integer.class));
    }
}
