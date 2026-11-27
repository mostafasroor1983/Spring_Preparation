package com.fintech.resilience.p01_psp;

/** Transient: worth retrying. */
public class PspUnavailableException extends RuntimeException {
    public PspUnavailableException(String msg) { super(msg); }
}
