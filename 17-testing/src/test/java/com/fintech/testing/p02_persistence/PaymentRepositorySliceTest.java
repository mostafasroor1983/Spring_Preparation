package com.fintech.testing.p02_persistence;

import com.fintech.testing.p01_domain.Payment;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;
import org.springframework.boot.test.autoconfigure.orm.jpa.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Layer 2b: JPA slice on H2 with the real Flyway migrations; each test rolls back. */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
class PaymentRepositorySliceTest {

    @Autowired PaymentRepository repo;
    @Autowired TestEntityManager em;

    static Payment p(String id, String key, String debtor, String amount, Payment.Status s, String at) {
        return new Payment(id, key, debtor, new BigDecimal(amount), new BigDecimal("0.50"), "GBP", s, Instant.parse(at));
    }

    @Test
    void totalSinceIgnoresRejectedAndOlderPayments() {
        em.persist(p("1", "k1", "alice", "100.00", Payment.Status.ACCEPTED, "2025-03-12T09:00:00Z"));
        em.persist(p("2", "k2", "alice", "50.00", Payment.Status.PENDING, "2025-03-12T10:00:00Z"));
        em.persist(p("3", "k3", "alice", "999.00", Payment.Status.REJECTED, "2025-03-12T11:00:00Z"));
        em.persist(p("4", "k4", "alice", "70.00", Payment.Status.ACCEPTED, "2025-03-11T23:00:00Z"));
        em.persist(p("5", "k5", "bob", "10.00", Payment.Status.ACCEPTED, "2025-03-12T09:00:00Z"));
        em.flush();
        assertThat(repo.totalSince("alice", Instant.parse("2025-03-12T00:00:00Z"))).isEqualByComparingTo("150.00");
        assertThat(repo.totalSince("nobody", Instant.EPOCH)).isEqualByComparingTo("0");
    }

    @Test
    void databaseConstraintsAreTheLastLineOfDefence() {
        em.persist(p("1", "same-key", "alice", "1.00", Payment.Status.ACCEPTED, "2025-03-12T09:00:00Z"));
        assertThatThrownBy(() -> repo.saveAndFlush(p("2", "same-key", "alice", "1.00", Payment.Status.ACCEPTED, "2025-03-12T09:00:00Z")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
