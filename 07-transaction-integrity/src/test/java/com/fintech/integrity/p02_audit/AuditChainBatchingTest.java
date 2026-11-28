package com.fintech.integrity.p02_audit;

import com.fintech.integrity.p03_ledger.AccountType;
import com.fintech.integrity.p03_ledger.LedgerService;
import com.fintech.integrity.p03_ledger.PostingCommand;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/** verifyChain pages through the log; a tiny batch size forces every link check across many page boundaries. */
@SpringBootTest(properties = "fintech.audit.verify-batch-size=3")
class AuditChainBatchingTest {

    @Autowired AuditService audit;
    @Autowired LedgerService ledger;
    @Autowired JdbcTemplate jdbc;
    @Autowired TransactionTemplate tx;

    @Test
    void chainIsVerifiedAcrossPageBoundariesAndTamperingAtABoundaryIsFound() {
        String run = UUID.randomUUID().toString().substring(0, 8);
        String cash = ledger.open("CASH:" + run, AccountType.ASSET).getCode();
        String wallet = ledger.open("WALLET:" + run, AccountType.LIABILITY).getCode();
        for (int i = 0; i < 10; i++) {
            ledger.post("b" + i + "-" + run, "deposit", List.of(PostingCommand.debit(cash, BigDecimal.ONE), PostingCommand.credit(wallet, BigDecimal.ONE)), "batch");
        }
        assertThat(audit.verifyChain()).isEmpty();

        List<Long> ids = jdbc.queryForList("select id from audit_events order by id", Long.class);
        long boundary = ids.get(3);                       // first row of the second page (batch size 3)
        String actor = jdbc.queryForObject("select actor from audit_events where id = ?", String.class, boundary);
        tx.executeWithoutResult(s -> jdbc.update("update audit_events set actor = 'mallory' where id = ?", boundary));
        try {
            assertThat(audit.verifyChain()).contains(boundary);
        } finally {
            tx.executeWithoutResult(s -> jdbc.update("update audit_events set actor = ? where id = ?", actor, boundary));
        }
        assertThat(audit.verifyChain()).isEmpty();
    }
}
