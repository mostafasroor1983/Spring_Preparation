package com.fintech.jpa.p01_domain;

import java.math.BigDecimal;

/** Package-private bridge used by tests to attempt an (ignored) mutation of an immutable entry. */
public final class LedgerEntryTestAccess {
    private LedgerEntryTestAccess() {}
    public static void tamper(LedgerEntry entry, BigDecimal amount) { entry.tamperAmountForTest(amount); }
}
