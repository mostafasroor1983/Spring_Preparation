package com.fintech.coordination.p01_lock;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The protected resource. It remembers the highest fencing token per key and refuses writes from older tokens.
 * This is the half of the pattern people forget: the lock service cannot stop a zombie client, only the resource can.
 */
public class FencedStorage {

    public static class StaleTokenException extends RuntimeException {
        public StaleTokenException(long token, long highest) { super("fencing token " + token + " < highest seen " + highest); }
    }

    private final Map<String, Long> highestToken = new ConcurrentHashMap<>();
    private final List<String> writes = new ArrayList<>();

    public synchronized void write(String key, long fencingToken, String value) {
        long highest = highestToken.getOrDefault(key, 0L);
        if (fencingToken < highest) throw new StaleTokenException(fencingToken, highest);
        highestToken.put(key, fencingToken);
        writes.add(key + "=" + value + "@" + fencingToken);
    }

    public List<String> writes() { return List.copyOf(writes); }
}
