package com.fintech.scaling.p03_sharding;

import jakarta.annotation.PreDestroy;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * N independent H2 databases, one per shard. The shard key is the customer id, so all of a customer's accounts
 * live together and single-customer transactions stay local. Cross-shard reports are scatter-gather.
 */
@Component
public class ShardedAccountStore {

    private final ShardRouter router;
    private final List<JdbcTemplate> shards = new ArrayList<>();

    public ShardedAccountStore(@Value("${fintech.sharding.shards:4}") int shardCount) {
        this.router = new ShardRouter(shardCount);
        for (int i = 0; i < shardCount; i++) {
            SimpleDriverDataSource ds = new SimpleDriverDataSource(new org.h2.Driver(),
                    "jdbc:h2:mem:shard" + i + "_" + System.nanoTime() + ";DB_CLOSE_DELAY=-1", "sa", "");
            JdbcTemplate jdbc = new JdbcTemplate(ds);
            jdbc.execute("create table accounts (account_id varchar(64) primary key, customer_id varchar(64) not null, balance numeric(19,4) not null)");
            shards.add(jdbc);
        }
    }

    public int shardOf(String customerId) { return router.shardFor(customerId); }

    public void insert(String customerId, String accountId, BigDecimal balance) {
        shards.get(shardOf(customerId)).update("insert into accounts(account_id, customer_id, balance) values (?,?,?)", accountId, customerId, balance);
    }

    /** Point lookup: needs the shard key. Looking up by account id alone would require a lookup index or scatter. */
    public Optional<BigDecimal> balance(String customerId, String accountId) {
        return shards.get(shardOf(customerId))
                .query("select balance from accounts where account_id = ?", (rs, i) -> rs.getBigDecimal(1), accountId).stream().findFirst();
    }

    /** Scatter-gather across all shards: the cost of a query without the shard key. */
    public BigDecimal totalBalance() {
        return shards.stream()
                .map(j -> j.queryForObject("select coalesce(sum(balance), 0) from accounts", BigDecimal.class))
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public int rowsOnShard(int shard) {
        return shards.get(shard).queryForObject("select count(*) from accounts", Integer.class);
    }

    public int shardCount() { return shards.size(); }

    @PreDestroy
    void close() { shards.forEach(j -> j.execute("shutdown")); }
}
