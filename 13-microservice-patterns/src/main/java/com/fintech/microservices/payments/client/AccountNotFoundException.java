package com.fintech.microservices.payments.client;

public class AccountNotFoundException extends RuntimeException {
    public AccountNotFoundException(String detail) { super(detail); }
}
