package com.fintech.internals.p03_tx;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Separate bean so calls go through the proxy (contrast with self-invocation in OuterTxService). */
@Service
public class InnerTxService {
    private final AuditRepository repo;

    public InnerTxService(AuditRepository repo) {
        this.repo = repo;
    }

    @Transactional(propagation = Propagation.REQUIRED)
    public void requiredInsertAndFail(String msg) {
        repo.insert(msg);
        throw new IllegalStateException("inner failure");
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void requiresNewInsert(String msg) {
        repo.insert(msg);
    }

    @Transactional(propagation = Propagation.NESTED)
    public void nestedInsertAndFail(String msg) {
        repo.insert(msg);
        throw new IllegalStateException("nested failure");
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void mandatory() {}

    @Transactional(propagation = Propagation.NEVER)
    public void never() {}

    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public boolean notSupportedHasTransaction() {
        return TransactionSynchronizationManager.isActualTransactionActive();
    }

    @Transactional(propagation = Propagation.SUPPORTS)
    public boolean supportsHasTransaction() {
        return TransactionSynchronizationManager.isActualTransactionActive();
    }
}
