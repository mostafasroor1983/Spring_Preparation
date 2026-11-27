package com.fintech.jpa.p01_domain;

import java.math.BigDecimal;

public class InsufficientFundsException extends RuntimeException {
    public InsufficientFundsException(String account, BigDecimal balance, BigDecimal requested) {
        super("Account " + account + " has " + balance + ", requested " + requested);
    }
}
