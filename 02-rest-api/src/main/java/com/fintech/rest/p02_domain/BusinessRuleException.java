package com.fintech.rest.p02_domain;

/** 422: request is well-formed but violates a domain rule (same-account transfer, limit exceeded...). */
public class BusinessRuleException extends RuntimeException {
    private final String code;

    public BusinessRuleException(String code, String message) {
        super(message);
        this.code = code;
    }

    public String getCode() {
        return code;
    }
}
