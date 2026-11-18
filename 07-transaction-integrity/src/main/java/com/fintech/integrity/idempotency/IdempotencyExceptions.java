package com.fintech.integrity.idempotency;

public final class IdempotencyExceptions {
    private IdempotencyExceptions() {}

    /** Same key, different payload: a client bug. Map to HTTP 422. */
    public static class PayloadMismatchException extends RuntimeException {
        public PayloadMismatchException(String key) { super("Idempotency key " + key + " was used with a different request"); }
    }

    /** Same key, first request still running: tell the client to retry later. Map to HTTP 409. */
    public static class InProgressException extends RuntimeException {
        public InProgressException(String key) { super("Request with idempotency key " + key + " is still in progress"); }
    }
}
