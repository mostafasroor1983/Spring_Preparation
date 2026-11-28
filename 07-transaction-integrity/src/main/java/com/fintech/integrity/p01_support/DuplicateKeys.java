package com.fintech.integrity.p01_support;

import org.springframework.dao.DuplicateKeyException;

import java.sql.SQLException;

/**
 * Recognises a <em>unique-key</em> violation, whichever layer reports it: Spring's {@link DuplicateKeyException}
 * (JdbcTemplate, repository proxies), Hibernate's {@code ConstraintViolationException} from a direct
 * {@code EntityManager.flush()}, or the raw driver exception.
 *
 * <p>Only SQLSTATE {@code 23505} (unique_violation; PostgreSQL and H2) means "duplicate". The rest of class 23 is NOT a
 * duplicate: NOT NULL (23502), foreign key (23503) and CHECK (23514) failures are real errors. Treating them as
 * duplicates would make a consumer report "already processed" and silently drop a message that was never applied.</p>
 */
public final class DuplicateKeys {
    static final String UNIQUE_VIOLATION = "23505";

    private DuplicateKeys() {}

    public static boolean isDuplicateKey(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof DuplicateKeyException) return true;
            if (c instanceof SQLException sql && UNIQUE_VIOLATION.equals(sql.getSQLState())) return true;
            if (c.getCause() == c) break;
        }
        return false;
    }
}
