package com.fintech.integrity.p04_reconciliation;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Three independent checks, run as a batch job and alerted on:
 * <ol>
 *   <li>Every journal balances (sum debits = sum credits).</li>
 *   <li>Each account's cached balance equals the balance derived from its postings.</li>
 *   <li>Trial balance: across the whole ledger, total debits = total credits.</li>
 * </ol>
 * Plus, in real systems: external reconciliation against bank/PSP statements (module 19, problem 09).
 */
@Service
public class ReconciliationService {

    public record Discrepancy(String check, String subject, String detail) {}
    public record Report(List<Discrepancy> discrepancies) {
        public boolean clean() { return discrepancies.isEmpty(); }
    }

    private final JdbcTemplate jdbc;

    public ReconciliationService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Transactional(readOnly = true)
    public Report reconcile() {
        List<Discrepancy> out = new ArrayList<>();

        jdbc.query("""
                select journal_id,
                       sum(case when direction = 'DEBIT' then amount else 0 end)  as debits,
                       sum(case when direction = 'CREDIT' then amount else 0 end) as credits
                from postings group by journal_id
                having sum(case when direction = 'DEBIT' then amount else -amount end) <> 0
                """, rs -> {
            out.add(new Discrepancy("JOURNAL_BALANCED", "journal " + rs.getLong("journal_id"),
                    "debits=" + rs.getBigDecimal("debits") + " credits=" + rs.getBigDecimal("credits")));
        });

        jdbc.query("""
                select a.code, a.type, a.balance,
                       coalesce(sum(case when p.direction = 'DEBIT' then p.amount else -p.amount end), 0) as net_debit
                from ledger_accounts a left join postings p on p.account_id = a.id
                group by a.id, a.code, a.type, a.balance
                """, rs -> {
            BigDecimal netDebit = rs.getBigDecimal("net_debit");
            boolean debitNormal = rs.getString("type").equals("ASSET") || rs.getString("type").equals("EXPENSE");
            BigDecimal derived = debitNormal ? netDebit : netDebit.negate();
            if (derived.compareTo(rs.getBigDecimal("balance")) != 0) {
                out.add(new Discrepancy("ACCOUNT_BALANCE", rs.getString("code"),
                        "cached=" + rs.getBigDecimal("balance") + " derived=" + derived));
            }
        });

        BigDecimal trial = jdbc.queryForObject(
                "select coalesce(sum(case when direction = 'DEBIT' then amount else -amount end), 0) from postings", BigDecimal.class);
        if (trial.signum() != 0) {
            out.add(new Discrepancy("TRIAL_BALANCE", "ledger", "debits - credits = " + trial));
        }
        return new Report(List.copyOf(out));
    }
}
