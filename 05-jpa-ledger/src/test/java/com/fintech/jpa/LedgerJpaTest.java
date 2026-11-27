package com.fintech.jpa;

import com.fintech.jpa.p01_domain.Account;
import com.fintech.jpa.p01_domain.InsufficientFundsException;
import com.fintech.jpa.p01_domain.LedgerEntry;
import com.fintech.jpa.p01_domain.LedgerEntryTestAccess;
import com.fintech.jpa.p02_repo.AccountRepository;
import com.fintech.jpa.p02_repo.LedgerEntryRepository;
import com.fintech.jpa.p03_service.LedgerService;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.ObjectOptimisticLockingFailureException;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Full Boot context: real Flyway run, Hibernate schema validation, real transactions (no @Transactional on tests). */
@SpringBootTest
class LedgerJpaTest {

    @Autowired LedgerService ledger;
    @Autowired AccountRepository accounts;
    @Autowired LedgerEntryRepository entries;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;
    @Autowired EntityManager em;

    private static final String ACC1 = "GB00DEMO00000001";

    @Test
    void flywayAppliedAllMigrationsAndHibernateValidatedTheMapping() {
        List<Map<String, Object>> history = jdbc.queryForList(
                "select version, description, success from flyway_schema_history where version is not null order by installed_rank"); // null version = schema-creation or repeatable rows
        assertThat(history).extracting(r -> r.get("version").toString()).containsExactly("1", "2", "3");
        assertThat(history).allSatisfy(r -> assertThat(r.get("success")).isIn(true, 1));
        assertThat(accounts.findByAccountNumber(ACC1)).isPresent(); // seed data from V3
    }

    @Test
    void creditAndDebitAppendLedgerLinesWithBalanceAfter() {
        String acc = newAccount("GB00TEST00000010", "100.00");
        ledger.credit(acc, new BigDecimal("50.25"), "ref-c1");
        ledger.debit(acc, new BigDecimal("20.00"), "ref-d1");

        Account a = accounts.findByAccountNumber(acc).orElseThrow();
        assertThat(a.getBalance()).isEqualByComparingTo("130.25");
        assertThat(a.getVersion()).isEqualTo(2);

        List<LedgerEntry> lines = entries.findByAccountIdOrderByIdAsc(a.getId());
        assertThat(lines).extracting(LedgerEntry::getType).containsExactly(LedgerEntry.Type.CREDIT, LedgerEntry.Type.DEBIT);
        assertThat(lines).extracting(LedgerEntry::getBalanceAfter)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("150.25"), new BigDecimal("130.25"));
        assertThat(ledger.reconciles(acc, new BigDecimal("100.00"))).isTrue();
    }

    @Test
    void overdraftIsRejectedAndNothingIsWritten() {
        String acc = newAccount("GB00TEST00000011", "10.00");
        assertThatThrownBy(() -> ledger.debit(acc, new BigDecimal("10.01"), "ref-x")).isInstanceOf(InsufficientFundsException.class);
        Account a = accounts.findByAccountNumber(acc).orElseThrow();
        assertThat(a.getBalance()).isEqualByComparingTo("10.00");
        assertThat(a.getVersion()).isZero();
        assertThat(entries.findByAccountIdOrderByIdAsc(a.getId())).isEmpty();
    }

    @Test
    void duplicateReferenceIsBlockedByUniqueConstraint() {
        String acc = newAccount("GB00TEST00000012", "10.00");
        ledger.credit(acc, BigDecimal.ONE, "same-ref");
        assertThatThrownBy(() -> ledger.credit(acc, BigDecimal.ONE, "same-ref")).isInstanceOf(DataIntegrityViolationException.class);
        assertThat(accounts.findByAccountNumber(acc).orElseThrow().getBalance()).isEqualByComparingTo("11.00"); // second tx rolled back
    }

    @Test
    void staleVersionUpdateIsRejected() {
        String acc = newAccount("GB00TEST00000013", "100.00");
        // Two "users" load the same version.
        Account first = tx.execute(s -> accounts.findByAccountNumber(acc).orElseThrow());
        Account second = tx.execute(s -> accounts.findByAccountNumber(acc).orElseThrow());
        assertThat(first.getVersion()).isEqualTo(second.getVersion());

        tx.executeWithoutResult(s -> { first.credit(BigDecimal.TEN); accounts.save(first); });     // version 0 -> 1
        assertThatThrownBy(() -> tx.executeWithoutResult(s -> { second.credit(BigDecimal.ONE); accounts.save(second); }))
                .isInstanceOf(ObjectOptimisticLockingFailureException.class);                       // where version=0 -> 0 rows

        Account reloaded = accounts.findByAccountNumber(acc).orElseThrow();
        assertThat(reloaded.getBalance()).isEqualByComparingTo("110.00");
        assertThat(reloaded.getVersion()).isEqualTo(1);
    }

    @Test
    void ledgerEntriesAreImmutable() {
        String acc = newAccount("GB00TEST00000014", "5.00");
        LedgerEntry saved = ledger.credit(acc, new BigDecimal("1.00"), "imm-1");

        tx.executeWithoutResult(s -> {
            LedgerEntry managed = em.find(LedgerEntry.class, saved.getId());
            LedgerEntryTestAccess.tamper(managed, new BigDecimal("999.00"));
            em.flush(); // @Immutable: Hibernate does not even dirty-check, no UPDATE issued
        });
        assertThat(entries.findById(saved.getId()).orElseThrow().getAmount()).isEqualByComparingTo("1.00");
    }

    @Test
    void moneyColumnsKeepFourDecimalScale() {
        String acc = newAccount("GB00TEST00000015", "0.10");
        ledger.credit(acc, new BigDecimal("0.2"), "scale");
        BigDecimal stored = jdbc.queryForObject("select balance from accounts where account_number = ?", BigDecimal.class, acc);
        assertThat(stored.scale()).isEqualTo(4);
        assertThat(stored).isEqualByComparingTo("0.3000"); // no 0.30000000000000004 nonsense: never use double for money
    }

    private String newAccount(String number, String opening) {
        tx.executeWithoutResult(s -> accounts.save(new Account(number, "GBP", new BigDecimal(opening))));
        return number;
    }
}
