package com.fintech.integrity.p03_ledger;

import com.fintech.integrity.p02_audit.AuditService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Atomic double-entry posting:
 * <ol>
 *   <li>build the journal, assert it balances (fails before any lock is taken)</li>
 *   <li>lock all touched accounts in id order (deadlock-free)</li>
 *   <li>apply every posting to its account (overdraft check inside)</li>
 *   <li>persist journal + postings, write audit event</li>
 * </ol>
 * All inside one transaction: a failure anywhere leaves no trace (except the audit of the failure, written by the caller
 * in a separate transaction if desired).
 */
@Service
public class LedgerService {

    private final LedgerAccountRepository accounts;
    private final JournalEntryRepository journals;
    private final AuditService audit;
    private final Clock clock;

    public LedgerService(LedgerAccountRepository accounts, JournalEntryRepository journals, AuditService audit, Clock clock) {
        this.accounts = accounts;
        this.journals = journals;
        this.audit = audit;
        this.clock = clock;
    }

    @Transactional
    public JournalEntry post(String idempotencyKey, String description, List<PostingCommand> commands, String actor) {
        Set<String> codes = commands.stream().map(PostingCommand::accountCode).collect(Collectors.toCollection(TreeSet::new));
        Map<String, LedgerAccount> byCode = accounts.lockAllByCode(codes).stream()
                .collect(Collectors.toMap(LedgerAccount::getCode, Function.identity()));
        if (byCode.size() != codes.size()) {
            codes.removeAll(byCode.keySet());
            throw new IllegalArgumentException("Unknown accounts: " + codes);
        }

        JournalEntry journal = new JournalEntry(idempotencyKey, description, Instant.now(clock));
        for (PostingCommand c : commands) {
            LedgerAccount account = byCode.get(c.accountCode());
            if (c.direction() == Direction.DEBIT) journal.debit(account, c.amount()); else journal.credit(account, c.amount());
        }
        journal.balanced();

        for (PostingCommand c : commands) {
            byCode.get(c.accountCode()).apply(c.direction(), c.amount());
        }
        JournalEntry saved = journals.save(journal);
        audit.record("JournalEntry", String.valueOf(saved.getId()), "POSTED", actor,
                description + " " + commands.stream().map(c -> c.direction() + " " + c.accountCode() + " " + c.amount()).toList());
        return saved;
    }

    @Transactional
    public LedgerAccount open(String code, AccountType type) {
        return accounts.findByCode(code).orElseGet(() -> accounts.save(new LedgerAccount(code, type)));
    }

    @Transactional(readOnly = true)
    public BigDecimal balance(String code) {
        return accounts.findByCode(code).orElseThrow().getBalance();
    }
}
