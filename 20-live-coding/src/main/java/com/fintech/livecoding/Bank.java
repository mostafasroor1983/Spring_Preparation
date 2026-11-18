package com.fintech.livecoding;

import java.math.BigDecimal;
import java.util.*;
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
    private final Map<String, Receipt> processed = new ConcurrentHashMap<>();
    private final List<Entry> journal = Collections.synchronizedList(new ArrayList<>());

    public void open(String id, BigDecimal initial) {
        if (initial.signum() < 0) throw new IllegalArgumentException("negative opening balance");
        if (accounts.putIfAbsent(id, new Account(id, initial.setScale(2))) != null) throw new IllegalArgumentException("exists: " + id);
    }

    public Receipt transfer(String transferId, String fromId, String toId, BigDecimal amount) {
        Receipt previous = processed.get(transferId);
        if (previous != null) return previous;                                  // idempotent replay
        if (amount == null || amount.signum() <= 0 || amount.scale() > 2) return remember(transferId, "INVALID_AMOUNT");
        if (fromId.equals(toId)) return remember(transferId, "SAME_ACCOUNT");
        Account from = accounts.get(fromId), to = accounts.get(toId);
        if (from == null || to == null) return remember(transferId, "UNKNOWN_ACCOUNT");

        Account first = from.id.compareTo(to.id) < 0 ? from : to;              // global order => no deadlock
        Account second = first == from ? to : from;
        first.lock.lock();
        try {
            second.lock.lock();
            try {
                Receipt raced = processed.get(transferId);                      // re-check under the lock
                if (raced != null) return raced;
                if (from.balance.compareTo(amount) < 0) return remember(transferId, "INSUFFICIENT_FUNDS");
                from.balance = from.balance.subtract(amount);
                to.balance = to.balance.add(amount);
                journal.add(new Entry(transferId, from.id, amount.negate(), from.balance));
                journal.add(new Entry(transferId, to.id, amount, to.balance));
                Receipt ok = new Receipt(transferId, Status.COMPLETED, null);
                processed.put(transferId, ok);
                return ok;
            } finally {
                second.lock.unlock();
            }
        } finally {
            first.lock.unlock();
        }
    }

    private Receipt remember(String transferId, String reason) {
        Receipt r = new Receipt(transferId, Status.REJECTED, reason);
        Receipt prior = processed.putIfAbsent(transferId, r);
        return prior != null ? prior : r;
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
