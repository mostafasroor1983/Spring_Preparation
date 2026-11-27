package com.fintech.concurrency.p02_transfer;

import java.math.BigDecimal;
import java.util.concurrent.locks.ReentrantLock;

/** In-memory account guarded by its own ReentrantLock (interruptible and tryLock-able, unlike synchronized). */
public class Account {
    private final long id;
    private BigDecimal balance;
    final ReentrantLock lock = new ReentrantLock();

    public Account(long id, BigDecimal balance) {
        this.id = id;
        this.balance = balance;
    }

    public long id() { return id; }

    public BigDecimal balance() {
        lock.lock();
        try { return balance; } finally { lock.unlock(); }
    }

    void debit(BigDecimal amount) {
        if (balance.compareTo(amount) < 0) throw new IllegalStateException("insufficient funds in " + id);
        balance = balance.subtract(amount);
    }

    void credit(BigDecimal amount) { balance = balance.add(amount); }
}
