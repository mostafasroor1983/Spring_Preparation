package com.fintech.outbox.p05_inbox;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.time.Clock;
import java.time.Instant;

@Repository
public class InboxRepository {
    private final JdbcTemplate jdbc;
    private final Clock clock;

    public InboxRepository(JdbcTemplate jdbc, Clock clock) { this.jdbc = jdbc; this.clock = clock; }

    /** @return false if (messageId, consumer) was already recorded. Call inside the effect's transaction. */
    public boolean recordOnce(String messageId, String consumer) {
        try {
            jdbc.update("insert into inbox(message_id, consumer, processed_at) values (?,?,?)", messageId, consumer, Instant.now(clock));
            return true;
        } catch (DuplicateKeyException e) {
            return false;
        }
    }
}
