package com.fintech.coordination.p01_lock;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.OptionalLong;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/** Single-process implementation with injected clock (tests advance time instead of sleeping). */
public class InMemoryLockStore implements LockStore {

    private record Lease(String owner, long expiresAtMillis) {}

    private final Map<String, Lease> leases = new ConcurrentHashMap<>();
    private final AtomicLong fence = new AtomicLong();
    private final Clock clock;

    public InMemoryLockStore(Clock clock) { this.clock = clock; }

    @Override
    public synchronized OptionalLong tryAcquire(String key, String owner, Duration ttl) {
        Lease current = leases.get(key);
        long now = clock.millis();
        if (current != null && current.expiresAtMillis() > now) {
            return OptionalLong.empty();
        }
        leases.put(key, new Lease(owner, now + ttl.toMillis()));
        return OptionalLong.of(fence.incrementAndGet());
    }

    @Override
    public synchronized boolean renew(String key, String owner, Duration ttl) {
        Lease current = leases.get(key);
        if (current == null || !current.owner().equals(owner) || current.expiresAtMillis() <= clock.millis()) return false;
        leases.put(key, new Lease(owner, clock.millis() + ttl.toMillis()));
        return true;
    }

    @Override
    public synchronized boolean release(String key, String owner) {
        Lease current = leases.get(key);
        if (current == null || !current.owner().equals(owner)) return false;
        leases.remove(key);
        return true;
    }
}
