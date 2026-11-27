package com.fintech.integrity.p05_idempotency;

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

    /**
     * This attempt's reservation was taken over (it ran longer than the in-progress timeout and another attempt
     * claimed the key). Thrown inside the business transaction, so this attempt's effect rolls back. Map to HTTP 409.
     */
    public static class ReservationLostException extends RuntimeException {
        public ReservationLostException(String key) { super("Reservation for idempotency key " + key + " was taken over by another attempt"); }
    }
}
