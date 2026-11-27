package com.fintech.jpa;

import com.fintech.jpa.p01_domain.Account;
import com.fintech.jpa.p02_repo.AccountRepository;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.jdbc.AutoConfigureTestDatabase;
import org.springframework.boot.test.autoconfigure.orm.jpa.DataJpaTest;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Slice test: only JPA infrastructure + Flyway. Each test is wrapped in a transaction that rolls back,
 * so {@code em.flush()} is needed to actually hit the database and trigger constraints/version bumps.
 */
@DataJpaTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE) // keep the configured H2 URL + Flyway
class AccountRepositorySliceTest {

    @Autowired AccountRepository accounts;
    @Autowired EntityManager em;

    @Test
    void versionStartsAtZeroAndIncrementsOnFlush() {
        Account a = accounts.save(new Account("GB00SLICE0000001", "GBP", new BigDecimal("1.00")));
        em.flush();
        assertThat(a.getVersion()).isZero();
        a.credit(BigDecimal.ONE);
        em.flush();
        assertThat(a.getVersion()).isEqualTo(1);
    }

    @Test
    void pessimisticFinderReturnsTheRow() {
        accounts.save(new Account("GB00SLICE0000002", "GBP", new BigDecimal("1.00")));
        em.flush();
        assertThat(accounts.findByAccountNumberForUpdate("GB00SLICE0000002")).isPresent();
    }
}
