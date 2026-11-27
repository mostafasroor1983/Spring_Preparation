package com.fintech.testing;

import com.fintech.testing.p01_domain.Payment;
import com.fintech.testing.p03_client.PspClient;
import com.fintech.testing.p04_service.PaymentService;

import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Layer 4: the real database engine. Run: mvn test -pl 17-testing -Ptestcontainers
 *
 * <p>Normally {@code @ServiceConnection} (Boot 3.1+) would wire the datasource from the container. With this repo's
 * pinned Spring Framework 6.2.7 under Boot 3.2.0 it fails with "No ConnectionDetailsFactory found" (Boot's generic
 * type matching of the factory vs Framework 6.2's stricter ResolvableType rules), so the classic
 * {@code @DynamicPropertySource} is used. Once Boot and Framework versions match, @ServiceConnection is the shorter form.</p>
 */
@Tag("docker")
@Testcontainers
@SpringBootTest
class PostgresContainerTest {

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine");

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry r) {
        r.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        r.add("spring.datasource.username", POSTGRES::getUsername);
        r.add("spring.datasource.password", POSTGRES::getPassword);
    }

    @Autowired PaymentService service;
    @Autowired JdbcTemplate jdbc;
    @MockBean PspClient psp;

    @Test
    void flywayMigrationsAndQueriesWorkOnRealPostgres() {
        when(psp.authorize(anyString(), any(), anyString())).thenReturn(PspClient.Outcome.AUTHORIZED);
        var r = service.pay(new PaymentService.Command(UUID.randomUUID().toString(), "erin", new BigDecimal("12.34"), "EUR"));
        assertThat(r.status()).isEqualTo(Payment.Status.ACCEPTED);
        assertThat(jdbc.queryForObject("select version()", String.class)).startsWith("PostgreSQL 16");
        // A constraint H2 would also enforce, but the error codes/messages differ: this is why you test on the real engine.
        assertThatThrownBy(() -> jdbc.update("insert into payments(id, idempotency_key, debtor, amount, fee, currency, status, created_at) values ('x','y','z',-1,0,'EUR','ACCEPTED',now())"))
                .hasMessageContaining("payments_amount_check");
    }
}
