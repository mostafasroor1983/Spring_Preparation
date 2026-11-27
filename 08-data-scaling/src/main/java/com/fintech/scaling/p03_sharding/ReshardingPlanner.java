package com.fintech.scaling.p03_sharding;

import java.util.List;

/** Quantifies why naive hash-mod sharding hurts when you add capacity. Consistent hashing is in module 11. */
public final class ReshardingPlanner {
    private ReshardingPlanner() {}

    /** Fraction of keys whose shard changes when going from {@code from} shards to {@code to} shards. */
    public static double movedFraction(List<String> keys, int from, int to) {
        ShardRouter a = new ShardRouter(from), b = new ShardRouter(to);
        long moved = keys.stream().filter(k -> a.shardFor(k) != b.shardFor(k)).count();
        return (double) moved / keys.size();
    }
}
