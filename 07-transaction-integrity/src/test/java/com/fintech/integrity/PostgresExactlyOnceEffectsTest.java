package com.fintech.integrity;

import org.junit.jupiter.api.Tag;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** Every {@link ExactlyOnceEffectsTest} scenario on real PostgreSQL 16 (run with -Ptestcontainers). */
@Tag("docker")
class PostgresExactlyOnceEffectsTest extends ExactlyOnceEffectsTest {
    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry r) {
        PostgresSupport.register(r);
    }
}
