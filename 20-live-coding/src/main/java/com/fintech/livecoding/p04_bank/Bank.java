package com.fintech.livecoding.p04_bank;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.locks.ReentrantLock;

/**
 * Task 4 (30 min): "implement transfer(from, to, amount)". What the interviewer is checking:
 * validation, BigDecimal, atomic debit+credit, no deadlock (lock ordering), idempotency, an audit trail,
 * and that money is conserved under concurrency.
 */
public class Bank {

    public enum Status { COMPLETED, REJECTED }
    public record Receipt(String transferId, Status status, String reason) {}
    public record Entry(String transferId, String account, BigDecimal delta, BigDecimal balanceAfter) {}

    private static final class Account {
        final String id; BigDecimal balance; final ReentrantLock lock = new ReentrantLock();
        Account(String id, BigDecimal balance) { this.id = id; this.balance = balance; }
    }

    private final Map<String, Account> accounts = new ConcurrentHashMap<>();
    /** transferId -> its single outcome. The first caller reserves the id; every other caller waits for that outcome. */
    private final Map<String, CompletableFuture<Receipt>> processed = new ConcurrentHashMap<>();
    private final List<Entry> journal = Collections.synchronizedList(new ArrayList<>());

    public void open(String id, BigDecimal initial) {
        if (initial.signum() < 0) throw new IllegalArgumentException("negative opening balance");
        if (accounts.putIfAbsent(id, new Account(id, initial.setScale(2))) != null) throw new IllegalArgumentException("exists: " + id);
    }

    /**
     * Idempotency is reserved per transfer id BEFORE taking account locks. A re-check under the account locks is not
     * enough: the same id reused on A->B and C->D takes disjoint locks, so both callers would pass it.
     */
    public Receipt transfer(String transferId, String fromId, String toId, BigDecimal amount) {
        CompletableFuture<Receipt> mine = new CompletableFuture<>();
        CompletableFuture<Receipt> existing = processed.putIfAbsent(transferId, mine);
        if (existing != null) return existing.join();                           // replay, or wait for the in-flight one
        try {
            Receipt r = execute(transferId, fromId, toId, amount);
            mine.complete(r);
            return r;
        } catch (RuntimeException e) {                                          // unexpected failure: free the id for a retry
            processed.remove(transferId, mine);
            mine.completeExceptionally(e);
            throw e;
        }
    }

    private Receipt execute(String transferId, String fromId, String toId, BigDecimal amount) {
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2) return rejected(transferId, "INVALID_AMOUNT");
        if (fromId.equals(toId)) return rejected(transferId, "SAME_ACCOUNT");
        Account from = accounts.get(fromId), to = accounts.get(toId);
        if (from == null || to == null) return rejected(transferId, "UNKNOWN_ACCOUNT");

        Account first = from.id.compareTo(to.id) < 0 ? from : to;              // global order => no deadlock
        Account second = first == from ? to : from;
        first.lock.lock();
        try {
            second.lock.lock();
            try {
                if (from.balance.compareTo(amount) < 0) return rejected(transferId, "INSUFFICIENT_FUNDS");
                from.balance = from.balance.subtract(amount);
                to.balance = to.balance.add(amount);
                journal.add(new Entry(transferId, from.id, amount.negate(), from.balance));
                journal.add(new Entry(transferId, to.id, amount, to.balance));
                return new Receipt(transferId, Status.COMPLETED, null);
            } finally {
                second.lock.unlock();
            }
        } finally {
            first.lock.unlock();
        }
    }

    private static Receipt rejected(String transferId, String reason) {
        return new Receipt(transferId, Status.REJECTED, reason);
    }

    public BigDecimal balance(String id) {
        Account a = accounts.get(id);
        a.lock.lock();
        try { return a.balance; } finally { a.lock.unlock(); }
    }

    public BigDecimal totalMoney() {
        return accounts.keySet().stream().map(this::balance).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public List<Entry> journal() { synchronized (journal) { return List.copyOf(journal); } }
}
