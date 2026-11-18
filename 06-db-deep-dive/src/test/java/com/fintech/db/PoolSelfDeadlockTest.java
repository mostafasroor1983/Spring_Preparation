package com.fintech.db;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.CannotCreateTransactionException;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * The classic production outage: pool of N, N concurrent requests each doing REQUIRES_NEW (or a nested
 * TransactionTemplate) -> every thread holds one connection and waits for a second one. Reproduced with N=1.
 */
class PoolSelfDeadlockTest {

    @Test
    void requiresNewWithExhaustedPoolTimesOutInsteadOfHangingForever() {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl("jdbc:h2:mem:selfdeadlock;DB_CLOSE_DELAY=-1");
        cfg.setUsername("sa");
        cfg.setMaximumPoolSize(1);
        cfg.setConnectionTimeout(300);
        try (HikariDataSource ds = new HikariDataSource(cfg)) {
            var txm = new DataSourceTransactionManager(ds);
            var outer = new TransactionTemplate(txm);
            var inner = new TransactionTemplate(txm);
            inner.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
            JdbcTemplate jdbc = new JdbcTemplate(ds);

            long start = System.nanoTime();
            assertThatThrownBy(() -> outer.executeWithoutResult(s -> {
                jdbc.queryForObject("select 1", Integer.class);        // outer holds the only connection
                inner.executeWithoutResult(s2 -> jdbc.queryForObject("select 1", Integer.class)); // needs a second one
            })).isInstanceOf(CannotCreateTransactionException.class);
            long ms = (System.nanoTime() - start) / 1_000_000;
            assertThat(ms).isLessThan(5_000); // thanks to connection-timeout; the default 30s would look like a hang
        }
    }
}
