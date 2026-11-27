package com.fintech.scaling.p02_replica;

import java.time.Clock;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers each user's last write; reads within {@code window} after it go to the primary.
 * In production the "user" is the session/customer id and the map lives in a cookie, Redis, or a header
 * (e.g. the primary's LSN/GTID that the replica must have applied).
 */
public class ReadYourWritesGuard {

    private final Map<String, Long> lastWriteAt = new ConcurrentHashMap<>();
    private final ThreadLocal<String> currentUser = new ThreadLocal<>();
    private final Duration window;
    private final Clock clock;

    public ReadYourWritesGuard(Duration window, Clock clock) {
        this.window = window;
        this.clock = clock;
    }

    public void asUser(String user) { currentUser.set(user); }
    public void clearUser() { currentUser.remove(); }

    public void recordWrite() {
        String u = currentUser.get();
        if (u != null) lastWriteAt.put(u, clock.millis());
    }

    public boolean mustReadFromPrimary() {
        String u = currentUser.get();
        if (u == null) return false;
        Long t = lastWriteAt.get(u);
        return t != null && clock.millis() - t < window.toMillis();
    }
}
