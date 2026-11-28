package com.fintech.integrity;

import org.junit.jupiter.api.Tag;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Every {@link IdempotencyTest} scenario on real PostgreSQL 16 (run with -Ptestcontainers). */
@Tag("docker")
class PostgresIdempotencyTest extends IdempotencyTest {
    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry r) {
        PostgresSupport.register(r);
    }
}
