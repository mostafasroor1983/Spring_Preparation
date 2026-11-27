package com.fintech.integrity.p03_ledger;

/** Normal balance side: assets/expenses grow with debits, liabilities/equity/revenue grow with credits. */
public enum AccountType {
    ASSET(Direction.DEBIT), EXPENSE(Direction.DEBIT),
    LIABILITY(Direction.CREDIT), EQUITY(Direction.CREDIT), REVENUE(Direction.CREDIT);

    public final Direction normalSide;

    AccountType(Direction normalSide) { this.normalSide = normalSide; }
}
