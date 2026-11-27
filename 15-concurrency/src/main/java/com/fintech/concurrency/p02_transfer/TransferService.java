package com.fintech.concurrency.p02_transfer;

import java.math.BigDecimal;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.TimeUnit;

/**
 * Three ways to move money between two in-memory accounts atomically (debit + credit or nothing):
 * <ol>
 *   <li>{@link #naive}: lock "from" then "to". A->B and B->A concurrently = classic deadlock.</li>
 *   <li>{@link #ordered}: always lock the lower id first. Global order => no cycle => no deadlock.</li>
 *   <li>{@link #tryLockWithBackoff}: never wait forever; release and retry with jitter (livelock-safe).</li>
 * </ol>
 * The overdraft check happens while both locks are held, so balance invariants hold. Same principle as the
 * database version in module 06 (lock ordering by primary key).
 */
public class TransferService {

    public void naive(Account from, Account to, BigDecimal amount, Runnable afterFirstLock) throws InterruptedException {
        from.lock.lockInterruptibly();   // interruptible so the deadlock test can clean up
        try {
            afterFirstLock.run();
            to.lock.lockInterruptibly();
            try {
                move(from, to, amount);
            } finally {
                to.lock.unlock();
            }
        } finally {
            from.lock.unlock();
        }
    }

    public void ordered(Account from, Account to, BigDecimal amount) {
        if (from == to) throw new IllegalArgumentException("same account");
        Account first = from.id() < to.id() ? from : to;
        Account second = first == from ? to : from;
        first.lock.lock();
        try {
            second.lock.lock();
            try {
                move(from, to, amount);
            } finally {
                second.lock.unlock();
            }
        } finally {
            first.lock.unlock();
        }
    }

    public boolean tryLockWithBackoff(Account from, Account to, BigDecimal amount, long timeoutMs) throws InterruptedException {
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(timeoutMs);
        while (System.nanoTime() < deadline) {
            if (from.lock.tryLock()) {
                try {
                    if (to.lock.tryLock()) {
                        try {
                            move(from, to, amount);
                            return true;
                        } finally {
                            to.lock.unlock();
                        }
                    }
                } finally {
                    from.lock.unlock();
                }
            }
            Thread.sleep(ThreadLocalRandom.current().nextInt(1, 3));   // jitter breaks symmetric retry (livelock)
        }
        return false;
    }

    private static void move(Account from, Account to, BigDecimal amount) {
        if (amount.signum() <= 0) throw new IllegalArgumentException("amount must be > 0");
        from.debit(amount);   // throws before any change if insufficient: nothing half-applied
        to.credit(amount);
    }
}
