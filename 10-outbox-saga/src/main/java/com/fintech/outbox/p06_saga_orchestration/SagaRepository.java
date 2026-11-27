package com.fintech.outbox.p06_saga_orchestration;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Clock;
import java.time.Instant;
import java.util.Optional;

/** Durable saga state: the orchestrator can crash at any point and be resumed from the last persisted step. */
@Repository
public class SagaRepository {

    public record SagaRow(String id, String type, String state, int currentStep, String payload) {}

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public SagaRepository(JdbcTemplate jdbc, Clock clock) { this.jdbc = jdbc; this.clock = clock; }

    public void create(String id, String type, String payload) {
        jdbc.update("insert into saga_instances(id, saga_type, state, current_step, payload, updated_at) values (?,?,?,?,?,?)",
                id, type, "RUNNING", 0, payload, Instant.now(clock));
    }

    public void update(String id, String state, int step) {
        jdbc.update("update saga_instances set state = ?, current_step = ?, updated_at = ? where id = ?", state, step, Instant.now(clock), id);
    }

    public Optional<SagaRow> find(String id) {
        return jdbc.query("select id, saga_type, state, current_step, payload from saga_instances where id = ?",
                (rs, i) -> new SagaRow(rs.getString(1), rs.getString(2), rs.getString(3), rs.getInt(4), rs.getString(5)), id).stream().findFirst();
    }
}
