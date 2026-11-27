package com.fintech.integrity.p03_ledger;

import java.math.BigDecimal;

public record PostingCommand(String accountCode, Direction direction, BigDecimal amount) {
    public static PostingCommand debit(String account, BigDecimal amount) { return new PostingCommand(account, Direction.DEBIT, amount); }
    public static PostingCommand credit(String account, BigDecimal amount) { return new PostingCommand(account, Direction.CREDIT, amount); }
}
