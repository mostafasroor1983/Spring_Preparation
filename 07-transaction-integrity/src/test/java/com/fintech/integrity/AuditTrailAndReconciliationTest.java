package com.fintech.integrity;

import com.fintech.integrity.audit.AuditEvent;
import com.fintech.integrity.audit.AuditService;
import com.fintech.integrity.ledger.AccountType;
import com.fintech.integrity.ledger.LedgerService;
import com.fintech.integrity.ledger.PostingCommand;
import com.fintech.integrity.reconciliation.ReconciliationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class AuditTrailAndReconciliationTest {

    @Autowired LedgerService ledger;
    @Autowired AuditService audit;
    @Autowired ReconciliationService reconciliation;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    @Test
    void auditChainVerifiesAndDetectsTampering() {
        String run = UUID.randomUUID().toString().substring(0, 8);
        String cash = ledger.open("CASH:" + run, AccountType.ASSET).getCode();
        String w = ledger.open("WALLET:" + run, AccountType.LIABILITY).getCode();
        ledger.post("a1-" + run, "deposit", List.of(PostingCommand.debit(cash, new BigDecimal("10")), PostingCommand.credit(w, new BigDecimal("10"))), "alice");
        var j2 = ledger.post("a2-" + run, "deposit", List.of(PostingCommand.debit(cash, new BigDecimal("20")), PostingCommand.credit(w, new BigDecimal("20"))), "bob");

        assertThat(audit.verifyChain()).isEmpty();
        List<AuditEvent> trail = audit.trail("JournalEntry", String.valueOf(j2.getId()));
        assertThat(trail).hasSize(1);
        assertThat(trail.get(0).getPrevHash()).isNotEqualTo(AuditService.GENESIS);

        // A DBA "fixes" history with raw SQL: the chain breaks at exactly that row and every verification shows it.
        long tamperedId = trail.get(0).getId();
        tx.executeWithoutResult(s -> jdbc.update("update audit_events set actor = 'mallory' where id = ?", tamperedId));
        assertThat(audit.verifyChain()).contains(tamperedId);

        tx.executeWithoutResult(s -> jdbc.update("update audit_events set actor = 'bob' where id = ?", tamperedId)); // restore for other tests
        assertThat(audit.verifyChain()).isEmpty();
    }

    @Test
    void reconciliationIsCleanAfterNormalPostingsAndFlagsInjectedDrift() {
        String run = UUID.randomUUID().toString().substring(0, 8);
        String cash = ledger.open("CASH:" + run, AccountType.ASSET).getCode();
        String w = ledger.open("WALLET:" + run, AccountType.LIABILITY).getCode();
        ledger.post("r1-" + run, "deposit", List.of(PostingCommand.debit(cash, new BigDecimal("30")), PostingCommand.credit(w, new BigDecimal("30"))), "test");
        assertThat(reconciliation.reconcile().clean()).isTrue();

        // Drift injection 1: someone bumps a cached balance directly.
        tx.executeWithoutResult(s -> jdbc.update("update ledger_accounts set balance = balance + 1 where code = ?", w));
        var report = reconciliation.reconcile();
        assertThat(report.clean()).isFalse();
        assertThat(report.discrepancies()).anyMatch(d -> d.check().equals("ACCOUNT_BALANCE") && d.subject().equals(w));
        tx.executeWithoutResult(s -> jdbc.update("update ledger_accounts set balance = balance - 1 where code = ?", w));

        // Drift injection 2: a posting is deleted, breaking both the journal and the trial balance.
        Long journalId = jdbc.queryForObject("select id from journal_entries where idempotency_key = ?", Long.class, "r1-" + run);
        Long accountId = jdbc.queryForObject("select id from ledger_accounts where code = ?", Long.class, cash);
        tx.executeWithoutResult(s -> jdbc.update("delete from postings where journal_id = ? and account_id = ?", journalId, accountId));
        report = reconciliation.reconcile();
        assertThat(report.discrepancies()).extracting(ReconciliationService.Discrepancy::check)
                .contains("JOURNAL_BALANCED", "TRIAL_BALANCE", "ACCOUNT_BALANCE");
        tx.executeWithoutResult(s -> jdbc.update("insert into postings(journal_id, account_id, direction, amount) values (?,?,?,?)",
                journalId, accountId, "DEBIT", new BigDecimal("30.0000")));
        assertThat(reconciliation.reconcile().clean()).isTrue();
    }
}
