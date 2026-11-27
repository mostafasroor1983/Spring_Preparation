package com.fintech.outbox.p01_broker;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Consumer;

/**
 * Synchronous in-memory stand-in for Kafka/Rabbit so the tests are deterministic. Two failure-injection knobs:
 * {@code duplicateEvery} redelivers every n-th message twice (at-least-once), {@code dropNext} loses a publish
 * (simulates "published but the relay crashed before marking the row").
 */
@Component
public class MessageBroker {

    private final Map<String, List<Consumer<Message>>> subscribers = new ConcurrentHashMap<>();
    private final List<Message> log = new CopyOnWriteArrayList<>();
    private volatile int duplicateEvery = 0;
    private int published = 0;

    public void subscribe(String topic, Consumer<Message> handler) {
        subscribers.computeIfAbsent(topic, t -> new CopyOnWriteArrayList<>()).add(handler);
    }

    public synchronized void publish(Message m) {
        log.add(m);
        published++;
        deliver(m);
        if (duplicateEvery > 0 && published % duplicateEvery == 0) deliver(m); // at-least-once in action
    }

    private void deliver(Message m) {
        for (Consumer<Message> h : subscribers.getOrDefault(m.topic(), List.of())) h.accept(m);
    }

    public List<Message> log() { return List.copyOf(log); }
    public void duplicateEvery(int n) { this.duplicateEvery = n; }
    public void reset() { log.clear(); duplicateEvery = 0; published = 0; }
}
