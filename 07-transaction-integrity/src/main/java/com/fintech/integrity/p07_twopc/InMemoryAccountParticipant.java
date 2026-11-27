package com.fintech.integrity.p07_twopc;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public class InMemoryAccountParticipant implements Participant {

    private final String name;
    private BigDecimal balance;
    private final Map<String, BigDecimal> prepared = new ConcurrentHashMap<>();
    private final Map<String, State> states = new ConcurrentHashMap<>();
    private final boolean failOnPrepare;

    public InMemoryAccountParticipant(String name, BigDecimal balance, boolean failOnPrepare) {
        this.name = name;
        this.balance = balance;
        this.failOnPrepare = failOnPrepare;
    }

    @Override public String name() { return name; }

    @Override
    public synchronized boolean prepare(String txId, BigDecimal delta) {
        if (failOnPrepare || balance.add(delta).signum() < 0) {
            states.put(txId, State.ABORTED);
            return false;
        }
        prepared.put(txId, delta);          // "locks" held from here until commit/rollback
        states.put(txId, State.PREPARED);
        return true;
    }

    @Override
    public synchronized void commit(String txId) {
        BigDecimal delta = prepared.remove(txId);
        if (delta != null) balance = balance.add(delta);
        states.put(txId, State.COMMITTED);
    }

    @Override
    public synchronized void rollback(String txId) {
        prepared.remove(txId);
        states.put(txId, State.ABORTED);
    }

    @Override public State state(String txId) { return states.getOrDefault(txId, State.IDLE); }
    @Override public synchronized BigDecimal balance() { return balance; }
    public boolean holdsLocks() { return !prepared.isEmpty(); }
}
