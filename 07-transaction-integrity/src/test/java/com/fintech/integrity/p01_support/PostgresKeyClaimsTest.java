package com.fintech.integrity.p01_support;

import com.fintech.integrity.PostgresSupport;
import org.junit.jupiter.api.Tag;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/** On PostgreSQL the claim must use ON CONFLICT DO NOTHING (no exception path at all). */
@Tag("docker")
class PostgresKeyClaimsTest extends KeyClaimsTest {
    @Override
    boolean expectOnConflict() {
        return true;
    }

    @DynamicPropertySource
    static void postgres(DynamicPropertyRegistry r) {
        PostgresSupport.register(r);
    }
}
