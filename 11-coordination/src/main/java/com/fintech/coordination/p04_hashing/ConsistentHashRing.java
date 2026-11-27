package com.fintech.coordination.p04_hashing;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;

/**
 * Ring of 2^32 positions; each node is placed at {@code virtualNodes} points. A key maps to the first node clockwise.
 * Adding/removing a node only moves the keys between it and its predecessor(s): ~1/N of the keys instead of ~all.
 * Virtual nodes smooth the distribution and let heterogeneous nodes take proportional shares.
 */
public class ConsistentHashRing<N> {

    private final TreeMap<Long, N> ring = new TreeMap<>();
    private final int virtualNodes;

    public ConsistentHashRing(int virtualNodes) { this.virtualNodes = virtualNodes; }

    public void add(N node) {
        for (int i = 0; i < virtualNodes; i++) ring.put(hash(node + "#" + i), node);
    }

    public void remove(N node) {
        for (int i = 0; i < virtualNodes; i++) ring.remove(hash(node + "#" + i));
    }

    public N nodeFor(String key) {
        if (ring.isEmpty()) throw new IllegalStateException("empty ring");
        Map.Entry<Long, N> e = ring.ceilingEntry(hash(key));
        return (e == null ? ring.firstEntry() : e).getValue();  // wrap around
    }

    /** N distinct nodes clockwise from the key: replica placement (e.g. Cassandra/Dynamo style). */
    public List<N> replicasFor(String key, int count) {
        List<N> out = new ArrayList<>();
        if (ring.isEmpty()) return out;
        long h = hash(key);
        for (var e : ring.tailMap(h, true).values()) { if (!out.contains(e)) out.add(e); if (out.size() == count) return out; }
        for (var e : ring.values()) { if (!out.contains(e)) out.add(e); if (out.size() == count) return out; }
        return out;
    }

    static long hash(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes(StandardCharsets.UTF_8));
            return ((long) (d[0] & 0xff) << 24 | (d[1] & 0xff) << 16 | (d[2] & 0xff) << 8 | (d[3] & 0xff)) & 0xffffffffL;
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public int size() { return ring.size(); }
}
