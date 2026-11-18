package com.fintech.jpa.domain;

import java.math.BigDecimal;

public class InsufficientFundsException extends RuntimeException {
    public InsufficientFundsException(String account, BigDecimal balance, BigDecimal requested) {
        super("Account " + account + " has " + balance + ", requested " + requested);
    }
}
