package com.fintech.outbox.p02_outbox;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

@Repository
public class OutboxRepository {

    public record OutboxRow(long seq, String id, String aggregateType, String aggregateId, String eventType, String payload) {}

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public OutboxRepository(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /** Must be called inside the business transaction. */
    public String append(String aggregateType, String aggregateId, String eventType, String payload) {
        String id = UUID.randomUUID().toString();
        jdbc.update("insert into outbox(id, aggregate_type, aggregate_id, event_type, payload, created_at) values (?,?,?,?,?,?)",
                id, aggregateType, aggregateId, eventType, payload, Instant.now(clock));
        return id;
    }

    public List<OutboxRow> unpublished(int limit) {
        return jdbc.query("select seq, id, aggregate_type, aggregate_id, event_type, payload from outbox where published_at is null order by seq limit ?",
                (rs, i) -> new OutboxRow(rs.getLong("seq"), rs.getString("id"), rs.getString("aggregate_type"), rs.getString("aggregate_id"),
                        rs.getString("event_type"), rs.getString("payload")), limit);
    }

    public void markPublished(String id) {
        jdbc.update("update outbox set published_at = ? where id = ?", Instant.now(clock), id);
    }

    public int countUnpublished() {
        return jdbc.queryForObject("select count(*) from outbox where published_at is null", Integer.class);
    }

    public int countAll() {
        return jdbc.queryForObject("select count(*) from outbox", Integer.class);
    }
}
