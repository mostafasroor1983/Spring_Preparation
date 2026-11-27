package com.fintech.integrity.p01_support;

import org.springframework.dao.DataIntegrityViolationException;

/**
 * Spring translates JDBC/JPA exceptions into {@link DataIntegrityViolationException} only when they cross a
 * {@code @Repository} proxy (PersistenceExceptionTranslationPostProcessor) or the transaction commit. A direct
 * {@code EntityManager.flush()} throws Hibernate's own {@code ConstraintViolationException}. This helper accepts both.
 */
public final class DuplicateKeys {
    private DuplicateKeys() {}

    public static boolean isDuplicateKey(Throwable t) {
        for (Throwable c = t; c != null; c = c.getCause()) {
            if (c instanceof DataIntegrityViolationException
                    || c instanceof org.hibernate.exception.ConstraintViolationException
                    || c instanceof java.sql.SQLIntegrityConstraintViolationException) {
                return true;
            }
            if (c instanceof java.sql.SQLException sql && sql.getSQLState() != null && sql.getSQLState().startsWith("23")) {
                return true; // SQLSTATE class 23 = integrity constraint violation (portable)
            }
            if (c.getCause() == c) break;
        }
        return false;
    }
}
