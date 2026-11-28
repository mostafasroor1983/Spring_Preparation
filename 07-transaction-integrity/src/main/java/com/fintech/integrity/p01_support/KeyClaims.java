package com.fintech.integrity.p01_support;

import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * "Insert this row unless its key already exists", for claims whose duplicate is an <em>expected</em> outcome
 * (idempotency keys, processed message ids). Joins the caller's transaction.
 *
 * <ul>
 *   <li>PostgreSQL: {@code INSERT ... ON CONFLICT (key) DO NOTHING}. A concurrent, uncommitted insert of the same key
 *       makes this statement wait for that transaction and then insert nothing. No exception, no rollback, no log.</li>
 *   <li>Other databases (H2 2.2 has no ON CONFLICT, even in PostgreSQL mode): a plain insert through JDBC with the
 *       unique violation translated to {@code false}. JDBC on purpose: a failed statement on the EntityManager would
 *       mark the JPA transaction rollback-only, and Hibernate logs every constraint violation at ERROR.</li>
 * </ul>
 *
 * <p>Table and column names are compile-time constants of the calling code, never user input.</p>
 */
@Component
public class KeyClaims {

    private final JdbcTemplate jdbc;
    private final boolean onConflictSupported;

    public KeyClaims(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        String product = jdbc.execute((ConnectionCallback<String>) c -> c.getMetaData().getDatabaseProductName());
        this.onConflictSupported = product != null && product.toLowerCase().contains("postgres");
    }

    /** @return true if the row was inserted (this caller owns the key), false if the key already existed. */
    public boolean insertIfAbsent(String table, String keyColumn, Map<String, Object> columns) {
        Map<String, Object> ordered = new LinkedHashMap<>(columns);
        List<Object> args = new ArrayList<>(ordered.values());
        String sql = "insert into " + table + " (" + String.join(", ", ordered.keySet()) + ") values ("
                + String.join(", ", Collections.nCopies(ordered.size(), "?")) + ")";
        if (onConflictSupported) {
            return jdbc.update(sql + " on conflict (" + keyColumn + ") do nothing", args.toArray()) == 1;
        }
        try {
            return jdbc.update(sql, args.toArray()) == 1;
        } catch (DataAccessException e) {
            if (DuplicateKeys.isDuplicateKey(e)) return false;   // unique violation only; NOT NULL/FK/CHECK still fail
            throw e;
        }
    }

    boolean usesOnConflict() {
        return onConflictSupported;
    }
}
