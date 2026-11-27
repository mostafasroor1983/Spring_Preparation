package com.fintech.db.p03_service;

import com.zaxxer.hikari.HikariDataSource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import javax.sql.DataSource;
import java.sql.SQLException;

@Service
public class ConnectionProbeService {

    private final DataSource dataSource;
    private final ConnectionProbeService self;

    public ConnectionProbeService(DataSource dataSource, @org.springframework.context.annotation.Lazy ConnectionProbeService self) {
        this.dataSource = dataSource;
        this.self = self; // lazy self-proxy so the REQUIRES_NEW call below goes through the proxy
    }

    public int activeConnections() {
        try {
            return dataSource.unwrap(HikariDataSource.class).getHikariPoolMXBean().getActiveConnections();
        } catch (SQLException e) {
            throw new IllegalStateException(e);
        }
    }

    @Transactional
    public int[] activeInOuterThenInner() {
        touch();
        int outer = activeConnections();
        int inner = self.activeInRequiresNew();
        return new int[]{outer, inner};
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public int activeInRequiresNew() {
        touch();
        return activeConnections();
    }

    private void touch() {
        new org.springframework.jdbc.core.JdbcTemplate(dataSource).queryForObject("select 1", Integer.class);
    }
}
