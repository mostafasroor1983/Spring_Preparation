package com.fintech.kafka.p01_model;

public final class Topics {
    private Topics() {}
    public static final String PAYMENTS = "payments";
    public static final String PAYMENTS_DLT = "payments.DLT";
    public static final String LEDGER_DEBITS = "ledger.debits";
    public static final String LEDGER_CREDITS = "ledger.credits";
    public static final int PARTITIONS = 3;
}
