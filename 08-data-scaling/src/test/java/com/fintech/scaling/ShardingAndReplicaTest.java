package com.fintech.scaling;

import com.fintech.scaling.p02_replica.ReplicaRoutingDataSource;
import com.fintech.scaling.p02_replica.ReplicatedBalanceStore;
import com.fintech.scaling.p03_sharding.ReshardingPlanner;
import com.fintech.scaling.p03_sharding.ShardedAccountStore;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

@SpringBootTest
class ShardingAndReplicaTest {

    @Autowired ShardedAccountStore shards;
    @Autowired ReplicatedBalanceStore replicated;

    @Test
    void rowsAreSpreadAcrossShardsAndPointLookupsStayLocal() {
        for (int i = 0; i < 200; i++) {
            String customer = "cust-" + i;
            shards.insert(customer, "acc-" + i, new BigDecimal("1.00"));
        }
        for (int s = 0; s < shards.shardCount(); s++) {
            assertThat(shards.rowsOnShard(s)).isBetween(20, 80); // roughly uniform
        }
        assertThat(shards.balance("cust-7", "acc-7")).contains(new BigDecimal("1.0000"));
        assertThat(shards.balance("cust-8", "acc-7")).isEmpty();        // wrong shard key: row is invisible
        assertThat(shards.totalBalance()).isEqualByComparingTo("200");  // scatter-gather over all shards
    }

    @Test
    void hashModReshardingMovesMostKeys() {
        List<String> keys = IntStream.range(0, 10_000).mapToObj(i -> "cust-" + i).toList();
        double moved = ReshardingPlanner.movedFraction(keys, 4, 5);
        assertThat(moved).isGreaterThan(0.70);   // ~ (N-1)/N = 80 %; consistent hashing would move ~ 1/N = 20 %
    }

    @Test
    void readAfterWriteFromReplicaCanBeStaleAndReadYourWritesFixesIt() {
        String acc = "r-" + UUID.randomUUID();
        replicated.upsert(acc, new BigDecimal("10"));
        await().atMost(Duration.ofSeconds(3)).until(() -> replicated.read(acc) != null); // wait for first replication

        replicated.guard().clearUser();                          // anonymous: no read-your-writes protection
        replicated.upsert(acc, new BigDecimal("20"));
        assertThat(replicated.read(acc)).isEqualByComparingTo("10");            // STALE: replica has not applied yet
        assertThat(replicated.lastReadTarget()).isEqualTo(ReplicaRoutingDataSource.Target.REPLICA);
        await().atMost(Duration.ofSeconds(3)).untilAsserted(() -> assertThat(replicated.read(acc)).isEqualByComparingTo("20"));

        replicated.guard().asUser("alice");                      // alice writes, then reads her own write
        try {
            replicated.upsert(acc, new BigDecimal("30"));
            assertThat(replicated.read(acc)).isEqualByComparingTo("30");        // routed to primary: consistent
            assertThat(replicated.lastReadTarget()).isEqualTo(ReplicaRoutingDataSource.Target.PRIMARY);
        } finally {
            replicated.guard().clearUser();
        }
    }

    @Test
    void failureInjection_replicaDownDegradesReadsToPrimary() {
        String acc = "f-" + UUID.randomUUID();
        replicated.guard().clearUser();
        replicated.upsert(acc, new BigDecimal("5"));
        replicated.setReplicaHealthy(false);
        try {
            assertThat(replicated.read(acc)).isEqualByComparingTo("5");   // served although the replica has nothing yet
            assertThat(replicated.lastReadTarget()).isEqualTo(ReplicaRoutingDataSource.Target.PRIMARY);
        } finally {
            replicated.setReplicaHealthy(true);
        }
    }
}
