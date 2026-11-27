package com.fintech.microservices.p02_payments.p02_client;

public class AccountNotFoundException extends RuntimeException {
    public AccountNotFoundException(String detail) { super(detail); }
}
