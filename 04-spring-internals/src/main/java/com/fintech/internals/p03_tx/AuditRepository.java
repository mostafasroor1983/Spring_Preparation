package com.fintech.internals.p03_tx;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public class AuditRepository {
    private final JdbcTemplate jdbc;

    public AuditRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void insert(String msg) {
        jdbc.update("insert into audit_log(msg) values (?)", msg);
    }

    public List<String> all() {
        return jdbc.queryForList("select msg from audit_log order by id", String.class);
    }

    public void clear() {
        jdbc.update("delete from audit_log");
    }
}
