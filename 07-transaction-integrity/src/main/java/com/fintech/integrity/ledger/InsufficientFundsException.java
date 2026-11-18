package com.fintech.integrity.ledger;

import java.math.BigDecimal;

public class InsufficientFundsException extends RuntimeException {
    public InsufficientFundsException(String account, BigDecimal balance, BigDecimal requested) {
        super(account + " has " + balance + ", cannot debit " + requested);
    }
}
