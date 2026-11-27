package com.fintech.scaling.p06_cqrs;

import com.fintech.scaling.p05_eventsourcing.WalletEvent;
import jakarta.annotation.PreDestroy;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.BiConsumer;

/** Single-threaded async delivery: projections see events in order but with a delay (eventual consistency). */
@Component
public class ProjectionBus {

    private final List<BiConsumer<String, WalletEvent>> subscribers = new CopyOnWriteArrayList<>();
    private final ExecutorService executor = Executors.newSingleThreadExecutor(r -> new Thread(r, "projection-bus"));
    private volatile long artificialDelayMs = 0;

    public void subscribe(BiConsumer<String, WalletEvent> s) { subscribers.add(s); }

    public void publish(String aggregateId, WalletEvent e) {
        executor.submit(() -> {
            if (artificialDelayMs > 0) sleep(artificialDelayMs);
            subscribers.forEach(s -> s.accept(aggregateId, e));
        });
    }

    public void setArtificialDelayMs(long ms) { this.artificialDelayMs = ms; }

    @PreDestroy void shutdown() { executor.shutdownNow(); }

    private static void sleep(long ms) { try { Thread.sleep(ms); } catch (InterruptedException ie) { Thread.currentThread().interrupt(); } }
}
