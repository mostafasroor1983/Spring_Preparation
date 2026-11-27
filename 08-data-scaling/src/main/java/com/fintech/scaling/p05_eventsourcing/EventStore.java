package com.fintech.scaling.p05_eventsourcing;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.Instant;
import java.util.List;
import java.util.Optional;

/**
 * Append-only event stream per aggregate. The (aggregate_id, version) primary key IS the optimistic lock:
 * two writers that loaded the same version both try to append version+1 and exactly one succeeds.
 */
@Repository
public class EventStore {

    public record Stored(long version, WalletEvent event) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final Clock clock;

    public EventStore(JdbcTemplate jdbc, ObjectMapper json, Clock clock) {
        this.jdbc = jdbc;
        this.json = json;
        this.clock = clock;
    }

    @Transactional
    public void append(String aggregateId, long expectedVersion, List<WalletEvent> events) {
        long v = expectedVersion;
        for (WalletEvent e : events) {
            v++;
            try {
                jdbc.update("insert into wallet_events(aggregate_id, version, event_type, payload, created_at) values (?,?,?,?,?)",
                        aggregateId, v, e.getClass().getSimpleName(), write(e), Instant.now(clock));
            } catch (DuplicateKeyException conflict) {
                throw new ConcurrencyException(aggregateId, expectedVersion); // whole append rolls back
            }
        }
    }

    public List<Stored> load(String aggregateId, long afterVersion) {
        return jdbc.query("select version, payload from wallet_events where aggregate_id = ? and version > ? order by version",
                (rs, i) -> new Stored(rs.getLong("version"), read(rs.getString("payload"))), aggregateId, afterVersion);
    }

    public void saveSnapshot(WalletAggregate.State state) {
        int updated = jdbc.update("update wallet_snapshots set version = ?, state = ? where aggregate_id = ?", state.version(), write(state), state.id());
        if (updated == 0) jdbc.update("insert into wallet_snapshots(aggregate_id, version, state) values (?,?,?)", state.id(), state.version(), write(state));
    }

    public Optional<WalletAggregate.State> loadSnapshot(String aggregateId) {
        return jdbc.query("select state from wallet_snapshots where aggregate_id = ?",
                (rs, i) -> read(rs.getString("state"), WalletAggregate.State.class), aggregateId).stream().findFirst();
    }

    public long streamLength(String aggregateId) {
        Long v = jdbc.queryForObject("select coalesce(max(version), 0) from wallet_events where aggregate_id = ?", Long.class, aggregateId);
        return v == null ? 0 : v;
    }

    private String write(Object o) { try { return json.writeValueAsString(o); } catch (JsonProcessingException e) { throw new IllegalStateException(e); } }
    private WalletEvent read(String s) { return read(s, WalletEvent.class); }
    private <T> T read(String s, Class<T> t) { try { return json.readValue(s, t); } catch (JsonProcessingException e) { throw new IllegalStateException(e); } }
}
