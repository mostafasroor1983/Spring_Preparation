package com.fintech.scaling.p06_cqrs;

import com.fintech.scaling.p05_eventsourcing.WalletEvent;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Read model optimised for the query "balance by wallet", denormalised and rebuildable from events. */
@Component
public class WalletBalanceProjection {

    public record View(String owner, BigDecimal balance, long eventsApplied) {}

    private final Map<String, View> views = new ConcurrentHashMap<>();

    public WalletBalanceProjection(ProjectionBus bus) {
        bus.subscribe(this::on);
    }

    void on(String id, WalletEvent e) {
        views.compute(id, (k, v) -> {
            View cur = v == null ? new View(null, BigDecimal.ZERO, 0) : v;
            if (e instanceof WalletEvent.Opened o) return new View(o.owner(), cur.balance(), cur.eventsApplied() + 1);
            if (e instanceof WalletEvent.Deposited d) return new View(cur.owner(), cur.balance().add(d.amount()), cur.eventsApplied() + 1);
            if (e instanceof WalletEvent.Withdrawn w) return new View(cur.owner(), cur.balance().subtract(w.amount()), cur.eventsApplied() + 1);
            return cur;
        });
    }

    public View get(String id) { return views.get(id); }
    public void clear() { views.clear(); }
}
