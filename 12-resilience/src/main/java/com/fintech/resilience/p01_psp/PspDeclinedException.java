package com.fintech.resilience.p01_psp;

/** Business outcome: never retry (the card is declined, retrying is pointless and may double-charge). */
public class PspDeclinedException extends RuntimeException {
    public PspDeclinedException(String msg) { super(msg); }
}
