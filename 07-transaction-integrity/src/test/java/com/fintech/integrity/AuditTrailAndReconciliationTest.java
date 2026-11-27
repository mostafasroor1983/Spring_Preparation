package com.fintech.integrity;

import com.fintech.integrity.p02_audit.AuditEvent;
import com.fintech.integrity.p02_audit.AuditService;
import com.fintech.integrity.p03_ledger.AccountType;
import com.fintech.integrity.p03_ledger.LedgerService;
import com.fintech.integrity.p03_ledger.PostingCommand;
import com.fintech.integrity.p04_reconciliation.ReconciliationService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    void failureInjection_concurrentPostingsNeverForkTheChain() throws Exception {
        // Regression: record() used to read the last hash without a lock, so concurrent postings linked to the
        // same predecessor and verifyChain() reported tampering that never happened.
        int threads = 16, postsEach = 5;
        List<String[]> pairs = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            String run = UUID.randomUUID().toString().substring(0, 8);
            pairs.add(new String[]{ledger.open("CASH:" + run, AccountType.ASSET).getCode(),
                                   ledger.open("WALLET:" + run, AccountType.LIABILITY).getCode()});
        }
        long before = jdbc.queryForObject("select count(*) from audit_events", Long.class);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        try {
            CountDownLatch start = new CountDownLatch(1);
            List<Future<?>> done = new ArrayList<>();
            for (int i = 0; i < threads; i++) {
                String[] pair = pairs.get(i);
                done.add(pool.submit(() -> {
                    start.await();
                    for (int j = 0; j < postsEach; j++) {
                        ledger.post("race-" + UUID.randomUUID(), "deposit",
                                List.of(PostingCommand.debit(pair[0], BigDecimal.ONE), PostingCommand.credit(pair[1], BigDecimal.ONE)), "load");
                    }
                    return null;
                }));
            }
            start.countDown();
            for (Future<?> f : done) f.get(60, TimeUnit.SECONDS);
        } finally {
            pool.shutdownNow();
        }
        assertThat(jdbc.queryForObject("select count(*) from audit_events", Long.class)).isEqualTo(before + threads * postsEach);
        assertThat(audit.verifyChain()).isEmpty();
    }

    @Test
    void failureInjection_databaseRejectsAForkedRowWrittenBehindTheServicesBack() {
        String run = UUID.randomUUID().toString().substring(0, 8);
        String cash = ledger.open("CASH:" + run, AccountType.ASSET).getCode();
        String w = ledger.open("WALLET:" + run, AccountType.LIABILITY).getCode();
        ledger.post("f1-" + run, "deposit", List.of(PostingCommand.debit(cash, BigDecimal.TEN), PostingCommand.credit(w, BigDecimal.TEN)), "alice");
        String takenPrev = jdbc.queryForObject("select prev_hash from audit_events order by id desc limit 1", String.class);

        assertThatThrownBy(() -> tx.executeWithoutResult(s -> jdbc.update(
                "insert into audit_events(entity_type, entity_id, action, actor, payload, prev_hash, hash, created_at) values (?,?,?,?,?,?,?,?)",
                "JournalEntry", "x", "POSTED", "mallory", "{}", takenPrev, "f".repeat(64), java.sql.Timestamp.from(java.time.Instant.now()))))
                .isInstanceOf(DataIntegrityViolationException.class);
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
