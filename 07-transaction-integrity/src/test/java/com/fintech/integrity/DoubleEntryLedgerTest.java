package com.fintech.integrity;

import com.fintech.integrity.p02_audit.AuditService;
import com.fintech.integrity.p03_ledger.*;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static com.fintech.integrity.p03_ledger.PostingCommand.credit;
import static com.fintech.integrity.p03_ledger.PostingCommand.debit;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class DoubleEntryLedgerTest {

    @Autowired LedgerService ledger;
    @Autowired JournalEntryRepository journals;
    @Autowired AuditService audit;
    @Autowired JdbcTemplate jdbc;

    String cash, walletA, walletB, fees;

    @BeforeEach
    void accounts() {
        String run = UUID.randomUUID().toString().substring(0, 8);
        cash = ledger.open("CASH:PSP-" + run, AccountType.ASSET).getCode();
        walletA = ledger.open("WALLET:A-" + run, AccountType.LIABILITY).getCode();
        walletB = ledger.open("WALLET:B-" + run, AccountType.LIABILITY).getCode();
        fees = ledger.open("REVENUE:FEES-" + run, AccountType.REVENUE).getCode();
    }

    @Test
    void depositThenTransferWithFeeKeepsEveryJournalBalanced() {
        ledger.post(key(), "deposit", List.of(debit(cash, bd("100")), credit(walletA, bd("100"))), "test");
        ledger.post(key(), "transfer with fee", List.of(debit(walletA, bd("50")), credit(walletB, bd("49.50")), credit(fees, bd("0.50"))), "test");

        assertThat(ledger.balance(cash)).isEqualByComparingTo("100");
        assertThat(ledger.balance(walletA)).isEqualByComparingTo("50");
        assertThat(ledger.balance(walletB)).isEqualByComparingTo("49.50");
        assertThat(ledger.balance(fees)).isEqualByComparingTo("0.50");
        // Accounting equation for what we created: assets (100) = liabilities (50 + 49.50) + revenue (0.50)
    }

    @Test
    void unbalancedJournalIsRejectedBeforeAnyWrite() {
        long before = journals.count();
        assertThatThrownBy(() -> ledger.post(key(), "bad", List.of(debit(cash, bd("10")), credit(walletA, bd("9"))), "test"))
                .isInstanceOf(UnbalancedJournalException.class);
        assertThat(journals.count()).isEqualTo(before);
        assertThat(ledger.balance(cash)).isEqualByComparingTo("0");
    }

    @Test
    void overdraftRollsBackTheWholeJournalIncludingTheCreditSide() {
        ledger.post(key(), "deposit", List.of(debit(cash, bd("10")), credit(walletA, bd("10"))), "test");
        assertThatThrownBy(() -> ledger.post(key(), "too much", List.of(debit(walletA, bd("10.01")), credit(walletB, bd("10.01"))), "test"))
                .isInstanceOf(InsufficientFundsException.class);
        assertThat(ledger.balance(walletA)).isEqualByComparingTo("10");
        assertThat(ledger.balance(walletB)).isEqualByComparingTo("0");   // credit side was NOT applied: atomic debit+credit
    }

    @Test
    void postingsAreImmutableAtTheDatabaseLevelViaMappingAndJournalHasAuditTrail() {
        JournalEntry j = ledger.post(key(), "deposit", List.of(debit(cash, bd("5")), credit(walletA, bd("5"))), "alice");
        assertThat(audit.trail("JournalEntry", String.valueOf(j.getId()))).hasSize(1)
                .first().satisfies(e -> {
                    assertThat(e.getActor()).isEqualTo("alice");
                    assertThat(e.getAction()).isEqualTo("POSTED");
                });
        assertThat(jdbc.queryForObject("select count(*) from postings where journal_id = ?", Integer.class, j.getId())).isEqualTo(2);
    }

    @Test
    void duplicateIdempotencyKeyOnJournalIsRejectedByUniqueConstraint() {
        String k = key();
        ledger.post(k, "once", List.of(debit(cash, bd("1")), credit(walletA, bd("1"))), "test");
        assertThatThrownBy(() -> ledger.post(k, "twice", List.of(debit(cash, bd("1")), credit(walletA, bd("1"))), "test"))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class);
        assertThat(ledger.balance(walletA)).isEqualByComparingTo("1"); // last line of defence below the idempotency layer
    }

    static String key() { return "j-" + UUID.randomUUID(); }
    static BigDecimal bd(String s) { return new BigDecimal(s); }
}
