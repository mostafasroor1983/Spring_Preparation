package com.fintech.scaling.p05_eventsourcing;

import org.springframework.stereotype.Service;

import java.util.concurrent.atomic.AtomicLong;

/** Load = snapshot (if any) + events after it. Save = append uncommitted events; snapshot every N events. */
@Service
public class WalletRepository {

    static final int SNAPSHOT_EVERY = 10;

    private final EventStore store;
    private final AtomicLong eventsReadCounter = new AtomicLong();

    public WalletRepository(EventStore store) {
        this.store = store;
    }

    public WalletAggregate load(String id) {
        WalletAggregate w = store.loadSnapshot(id).map(WalletAggregate::fromSnapshot).orElseGet(() -> new WalletAggregate(id));
        var events = store.load(id, w.version());
        eventsReadCounter.addAndGet(events.size());
        events.forEach(s -> w.replay(s.event()));
        return w;
    }

    public void save(WalletAggregate w) {
        var events = w.uncommittedEvents();
        if (events.isEmpty()) return;
        long expected = w.version() - events.size();
        store.append(w.id(), expected, events);
        w.markCommitted();
        if (w.version() / SNAPSHOT_EVERY > expected / SNAPSHOT_EVERY) {
            store.saveSnapshot(w.snapshot());
        }
    }

    public long eventsRead() { return eventsReadCounter.get(); }
    public void resetCounter() { eventsReadCounter.set(0); }
}
