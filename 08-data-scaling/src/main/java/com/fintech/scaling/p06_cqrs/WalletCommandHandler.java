package com.fintech.scaling.p06_cqrs;

import com.fintech.scaling.p05_eventsourcing.WalletAggregate;
import com.fintech.scaling.p05_eventsourcing.WalletEvent;
import com.fintech.scaling.p05_eventsourcing.WalletRepository;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.List;

/** Write side: validates with the aggregate, appends events, publishes them to projections. */
@Service
public class WalletCommandHandler {

    private final WalletRepository wallets;
    private final ProjectionBus bus;

    public WalletCommandHandler(WalletRepository wallets, ProjectionBus bus) {
        this.wallets = wallets;
        this.bus = bus;
    }

    public void open(String id, String owner) {
        WalletAggregate w = wallets.load(id);
        w.open(owner);
        commit(w);
    }

    public void deposit(String id, BigDecimal amount, String ref) {
        WalletAggregate w = wallets.load(id);
        w.deposit(amount, ref);
        commit(w);
    }

    public void withdraw(String id, BigDecimal amount, String ref) {
        WalletAggregate w = wallets.load(id);
        w.withdraw(amount, ref);
        commit(w);
    }

    private void commit(WalletAggregate w) {
        List<WalletEvent> events = w.uncommittedEvents();
        wallets.save(w);
        events.forEach(e -> bus.publish(w.id(), e)); // after durable append; in production via outbox/CDC (module 10)
    }
}
