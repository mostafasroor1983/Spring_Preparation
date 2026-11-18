package com.fintech.resilience.psp;

/** Transient: worth retrying. */
public class PspUnavailableException extends RuntimeException {
    public PspUnavailableException(String msg) { super(msg); }
}
