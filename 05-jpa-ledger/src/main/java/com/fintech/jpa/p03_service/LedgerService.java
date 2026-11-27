package com.fintech.jpa.p03_service;

import com.fintech.jpa.p01_domain.Account;
import com.fintech.jpa.p01_domain.LedgerEntry;
import com.fintech.jpa.p02_repo.AccountRepository;
import com.fintech.jpa.p02_repo.LedgerEntryRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;

/**
 * Every balance change = account UPDATE (optimistically locked) + ledger INSERT, in one transaction.
 * The ledger line stores {@code balanceAfter}, so reconciliation can detect any drift.
 */
@Service
public class LedgerService {

    private final AccountRepository accounts;
    private final LedgerEntryRepository entries;
    private final Clock clock;

    public LedgerService(AccountRepository accounts, LedgerEntryRepository entries, Clock clock) {
        this.accounts = accounts;
        this.entries = entries;
        this.clock = clock;
    }

    @Transactional
    public LedgerEntry credit(String accountNumber, BigDecimal amount, String reference) {
        Account account = load(accountNumber);
        account.credit(amount);
        return entries.save(new LedgerEntry(account.getId(), LedgerEntry.Type.CREDIT, amount, account.getBalance(), reference, Instant.now(clock)));
    }

    @Transactional
    public LedgerEntry debit(String accountNumber, BigDecimal amount, String reference) {
        Account account = load(accountNumber);
        account.debit(amount);
        return entries.save(new LedgerEntry(account.getId(), LedgerEntry.Type.DEBIT, amount, account.getBalance(), reference, Instant.now(clock)));
    }

    @Transactional(readOnly = true)
    public boolean reconciles(String accountNumber, BigDecimal openingBalance) {
        Account account = load(accountNumber);
        BigDecimal expected = openingBalance.add(entries.netMovement(account.getId())).setScale(4);
        return expected.compareTo(account.getBalance()) == 0;
    }

    private Account load(String accountNumber) {
        return accounts.findByAccountNumber(accountNumber)
                .orElseThrow(() -> new IllegalArgumentException("No account " + accountNumber));
    }
}
