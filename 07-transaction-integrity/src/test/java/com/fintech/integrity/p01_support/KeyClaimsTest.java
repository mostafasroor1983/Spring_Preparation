package com.fintech.integrity.p01_support;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.DuplicateKeyException;

import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class KeyClaimsTest {

    @Autowired KeyClaims claims;

    /** H2 has no ON CONFLICT; the PostgreSQL subclass expects true. */
    boolean expectOnConflict() {
        return false;
    }

    @Test
    void picksTheStrategyForTheDatabase() {
        assertThat(claims.usesOnConflict()).isEqualTo(expectOnConflict());
    }

    @Test
    void firstClaimWinsAndADuplicateIsAReturnValueNotAnException() {
        String id = "m-" + UUID.randomUUID();
        Map<String, Object> row = Map.of("message_id", id, "processed_at", OffsetDateTime.now());
        assertThat(claims.insertIfAbsent("processed_messages", "message_id", row)).isTrue();
        assertThat(claims.insertIfAbsent("processed_messages", "message_id", row)).isFalse();
    }

    @Test
    void otherIntegrityViolationsAreNeverMistakenForDuplicates() {
        Map<String, Object> row = new HashMap<>();
        row.put("message_id", "m-" + UUID.randomUUID());
        row.put("processed_at", null);                                     // NOT NULL violation, not a duplicate
        assertThatThrownBy(() -> claims.insertIfAbsent("processed_messages", "message_id", row))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void onlyUniqueViolationsCountAsDuplicates() {
        // Regression: every SQLSTATE 23xxx used to count as "duplicate", so a NOT NULL / FK / CHECK failure on a claim
        // would have reported "already processed" and silently dropped the message.
        assertThat(DuplicateKeys.isDuplicateKey(new SQLException("dup", "23505"))).isTrue();
        assertThat(DuplicateKeys.isDuplicateKey(new DuplicateKeyException("dup"))).isTrue();
        assertThat(DuplicateKeys.isDuplicateKey(new RuntimeException(new SQLException("dup", "23505")))).isTrue();
        assertThat(DuplicateKeys.isDuplicateKey(new SQLException("not null", "23502"))).isFalse();
        assertThat(DuplicateKeys.isDuplicateKey(new SQLException("foreign key", "23503"))).isFalse();
        assertThat(DuplicateKeys.isDuplicateKey(new SQLException("check", "23514"))).isFalse();
        assertThat(DuplicateKeys.isDuplicateKey(new DataIntegrityViolationException("not null"))).isFalse();
    }
}
