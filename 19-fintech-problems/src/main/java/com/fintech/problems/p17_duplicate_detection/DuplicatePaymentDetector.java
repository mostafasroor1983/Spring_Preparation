package com.fintech.problems.p17_duplicate_detection;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;

/**
 * P17: catch accidental duplicate payments (double-click, file uploaded twice, ERP re-sent a batch) that have
 * DIFFERENT idempotency keys. Key = debtor + creditor + amount; look back over a window:
 * same normalised reference => DUPLICATE (block), no/different reference => SUSPECTED (hold for confirmation).
 */
public class DuplicatePaymentDetector {

    public enum Verdict { UNIQUE, SUSPECTED, DUPLICATE }
    public record Payment(String debtor, String creditor, BigDecimal amount, String reference, Instant at) {}
    private record Key(String debtor, String creditor, BigDecimal amount) {}

    private final Duration window;
    private final Map<Key, Deque<Payment>> recent = new HashMap<>();

    public DuplicatePaymentDetector(Duration window) { this.window = window; }

    public synchronized Verdict check(Payment p) {
        Key key = new Key(p.debtor(), p.creditor(), p.amount().stripTrailingZeros());
        Deque<Payment> q = recent.computeIfAbsent(key, k -> new ArrayDeque<>());
        while (!q.isEmpty() && q.peekFirst().at().isBefore(p.at().minus(window))) q.pollFirst();
        Verdict v = Verdict.UNIQUE;
        for (Payment prior : q) {
            if (norm(prior.reference()).equals(norm(p.reference())) && !norm(p.reference()).isEmpty()) { v = Verdict.DUPLICATE; break; }
            v = Verdict.SUSPECTED;
        }
        q.addLast(p);
        return v;
    }

    static String norm(String ref) {
        return ref == null ? "" : ref.toUpperCase().replaceAll("[^A-Z0-9]", "");
    }
}
