package com.fintech.microservices.p02_payments.p03_acl;

/**
 * The shape the 1990s core-banking system returns (think COBOL copybook over MQ). Upper-snake names, numeric
 * ISO-4217 currency, balance in minor units, single-letter status, yyyyMMdd date. None of this may leak upstream.
 */
public record LegacyAccountRecord(String ACCT_NO, String CCY_CD, long BAL_MINOR, String STAT, String OPEN_DT) {}
