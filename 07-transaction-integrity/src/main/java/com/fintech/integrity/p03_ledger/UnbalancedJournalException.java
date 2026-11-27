package com.fintech.integrity.p03_ledger;

import java.math.BigDecimal;

public class UnbalancedJournalException extends RuntimeException {
    public UnbalancedJournalException(BigDecimal debits, BigDecimal credits) {
        super("Journal is unbalanced: debits=" + debits + " credits=" + credits);
    }
}
