package com.fintech.db.p03_service;

import com.fintech.db.p01_domain.Account;
import com.fintech.db.p02_repo.AccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;

/** Three ways to move money between two rows. Each is one atomic transaction (debit + credit or nothing). */
@Service
public class TransferService {

    private final AccountRepository accounts;

    public TransferService(AccountRepository accounts) {
        this.accounts = accounts;
    }

    /** Optimistic: plain reads, @Version on the UPDATE. Conflicts surface as ObjectOptimisticLockingFailureException. */
    @Transactional
    public void transferOptimistic(Long fromId, Long toId, BigDecimal amount) {
        Account from = accounts.findById(fromId).orElseThrow();
        Account to = accounts.findById(toId).orElseThrow();
        from.debit(amount);
        to.credit(amount);
    }

    /** Pessimistic with deterministic lock ordering (lower id first): correct under contention, deadlock free. */
    @Transactional
    public void transferPessimisticOrdered(Long fromId, Long toId, BigDecimal amount) {
        Long first = Math.min(fromId, toId), second = Math.max(fromId, toId);
        Account a = accounts.lockById(first).orElseThrow();
        Account b = accounts.lockById(second).orElseThrow();
        Account from = a.getId().equals(fromId) ? a : b;
        Account to = from == a ? b : a;
        from.debit(amount);
        to.credit(amount);
    }

    /** Atomic SQL arithmetic: no entity state carried across statements, so no lost update is possible. */
    @Transactional
    public void transferAtomicSql(Long fromId, Long toId, BigDecimal amount) {
        if (accounts.addToBalance(fromId, amount.negate()) != 1) throw new IllegalStateException("no such account " + fromId);
        if (accounts.addToBalance(toId, amount) != 1) throw new IllegalStateException("no such account " + toId);
    }
}
