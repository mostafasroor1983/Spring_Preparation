package com.fintech.integrity;

import org.springframework.test.context.DynamicPropertyRegistry;
import org.testcontainers.containers.PostgreSQLContainer;

/**
 * One PostgreSQL 16 container shared by every {@code Postgres*Test} in this module (singleton pattern: started on first
 * use, removed by Testcontainers when the JVM exits). Only {@code @Tag("docker")} classes touch it, so the default
 * build never needs Docker.
 */
public final class PostgresSupport {
    private static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    private PostgresSupport() {}

    public static synchronized void register(DynamicPropertyRegistry r) {
        if (!POSTGRES.isRunning()) POSTGRES.start();
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
    }
}
