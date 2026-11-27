package com.fintech.problems.p20_snowflake_ids;

import java.util.function.LongSupplier;

/**
 * P20: unique, roughly time-ordered 64-bit ids without a central database (Twitter Snowflake layout):
 * 1 sign bit | 41 bits ms since custom epoch (~69 years) | 10 bits node id (1024 nodes) | 12 bits sequence (4096/ms/node).
 * Sortable by time, index-friendly (append-mostly B-tree), no coordination except unique node ids.
 * Clock moving backwards is the classic bug: tolerate small skew by waiting, refuse large jumps.
 */
public class SnowflakeIdGenerator {

    public static final long EPOCH = 1704067200000L;          // 2024-01-01T00:00:00Z
    static final int NODE_BITS = 10, SEQ_BITS = 12;
    static final long MAX_NODE = (1L << NODE_BITS) - 1, MAX_SEQ = (1L << SEQ_BITS) - 1;
    static final long MAX_BACKWARDS_MS = 5;

    public record Decoded(long timestampMillis, long node, long sequence) {}

    private final long node;
    private final LongSupplier clock;
    private long lastMs = -1;
    private long seq = 0;

    public SnowflakeIdGenerator(long node, LongSupplier clockMillis) {
        if (node < 0 || node > MAX_NODE) throw new IllegalArgumentException("node must be 0.." + MAX_NODE);
        this.node = node;
        this.clock = clockMillis;
    }

    public synchronized long next() {
        long now = clock.getAsLong();
        if (now < lastMs) {
            if (lastMs - now > MAX_BACKWARDS_MS) throw new IllegalStateException("clock moved backwards by " + (lastMs - now) + " ms");
            while (now < lastMs) now = clock.getAsLong();        // small NTP slew: wait it out
        }
        if (now == lastMs) {
            seq = (seq + 1) & MAX_SEQ;
            if (seq == 0) while ((now = clock.getAsLong()) <= lastMs) { /* 4096 ids this ms: spin to next ms */ }
        } else {
            seq = 0;
        }
        lastMs = now;
        return ((now - EPOCH) << (NODE_BITS + SEQ_BITS)) | (node << SEQ_BITS) | seq;
    }

    public static Decoded decode(long id) {
        return new Decoded((id >>> (NODE_BITS + SEQ_BITS)) + EPOCH, (id >>> SEQ_BITS) & MAX_NODE, id & MAX_SEQ);
    }
}
