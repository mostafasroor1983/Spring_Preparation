package com.fintech.scaling.p05_eventsourcing;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * State is a left-fold over events. Commands validate against current state and emit new events;
 * {@link #apply} is pure and is also used for replay (so it must never throw or do IO).
 */
public class WalletAggregate {

    public record State(String id, String owner, BigDecimal balance, long version) {}

    private final String id;
    private String owner;
    private BigDecimal balance = BigDecimal.ZERO;
    private long version = 0;                       // version of the last applied event
    private final List<WalletEvent> uncommitted = new ArrayList<>();

    public WalletAggregate(String id) { this.id = id; }

    public static WalletAggregate fromSnapshot(State s) {
        WalletAggregate w = new WalletAggregate(s.id());
        w.owner = s.owner(); w.balance = s.balance(); w.version = s.version();
        return w;
    }

    // ---- commands
    public void open(String owner) {
        if (this.owner != null) throw new IllegalStateException("already open");
        raise(new WalletEvent.Opened(owner));
    }

    public void deposit(BigDecimal amount, String reference) {
        requireOpen(); requirePositive(amount);
        raise(new WalletEvent.Deposited(amount, reference));
    }

    public void withdraw(BigDecimal amount, String reference) {
        requireOpen(); requirePositive(amount);
        if (balance.compareTo(amount) < 0) throw new IllegalStateException("insufficient funds: " + balance + " < " + amount);
        raise(new WalletEvent.Withdrawn(amount, reference));
    }

    // ---- event application (replay + new)
    public void replay(WalletEvent e) { apply(e); version++; }

    private void raise(WalletEvent e) { apply(e); version++; uncommitted.add(e); }

    private void apply(WalletEvent e) {
        if (e instanceof WalletEvent.Opened o) owner = o.owner();
        else if (e instanceof WalletEvent.Deposited d) balance = balance.add(d.amount());
        else if (e instanceof WalletEvent.Withdrawn w) balance = balance.subtract(w.amount());
    }

    private void requireOpen() { if (owner == null) throw new IllegalStateException("wallet not open"); }
    private static void requirePositive(BigDecimal a) { if (a == null || a.signum() <= 0) throw new IllegalArgumentException("amount must be > 0"); }

    public String id() { return id; }
    public BigDecimal balance() { return balance; }
    public long version() { return version; }
    public String owner() { return owner; }
    public List<WalletEvent> uncommittedEvents() { return List.copyOf(uncommitted); }
    public void markCommitted() { uncommitted.clear(); }
    public State snapshot() { return new State(id, owner, balance, version); }
}
