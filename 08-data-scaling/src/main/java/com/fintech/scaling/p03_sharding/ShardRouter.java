package com.fintech.scaling.p03_sharding;

import java.nio.charset.StandardCharsets;
import java.util.zip.CRC32;

/** Hash-mod routing: simple, uniform, but adding a shard remaps ~ (N-1)/N of all keys (see test). */
public final class ShardRouter {
    private final int shards;

    public ShardRouter(int shards) {
        if (shards <= 0) throw new IllegalArgumentException("shards must be > 0");
        this.shards = shards;
    }

    public int shardFor(String key) {
        CRC32 crc = new CRC32();
        crc.update(key.getBytes(StandardCharsets.UTF_8));
        return (int) (crc.getValue() % shards);
    }

    public int shards() { return shards; }
}
