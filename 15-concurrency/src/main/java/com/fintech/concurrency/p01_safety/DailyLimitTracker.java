package com.fintech.concurrency.p01_safety;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Check-then-act on a map: "if spent + amount <= limit then add". Even with a ConcurrentHashMap, doing get() and
 * put() as two calls lets two threads both pass the check. The fix is a single atomic compute().
 */
public final class DailyLimitTracker {

    public interface Tracker { boolean trySpend(String customer, BigDecimal amount); BigDecimal spent(String customer); }

    private DailyLimitTracker() {}

    public static class Racy implements Tracker {
        private final Map<String, BigDecimal> spent = new ConcurrentHashMap<>();
        private final BigDecimal limit;
        public Racy(BigDecimal limit) { this.limit = limit; }

        public boolean trySpend(String c, BigDecimal amount) {
            BigDecimal current = spent.getOrDefault(c, BigDecimal.ZERO);      // check
            if (current.add(amount).compareTo(limit) > 0) return false;
            Thread.yield();                                                    // widen the race window (failure injection)
            spent.merge(c, amount, BigDecimal::add);                           // act: too late, someone else also passed
            return true;
        }
        public BigDecimal spent(String c) { return spent.getOrDefault(c, BigDecimal.ZERO); }
    }

    public static class Atomic implements Tracker {
        private final ConcurrentHashMap<String, BigDecimal> spent = new ConcurrentHashMap<>();
        private final BigDecimal limit;
        public Atomic(BigDecimal limit) { this.limit = limit; }

        public boolean trySpend(String c, BigDecimal amount) {
            AtomicBoolean ok = new AtomicBoolean();
            spent.compute(c, (k, current) -> {                                 // per-key atomic: check and act together
                BigDecimal base = current == null ? BigDecimal.ZERO : current;
                if (base.add(amount).compareTo(limit) > 0) return base;
                ok.set(true);
                return base.add(amount);
            });
            return ok.get();
        }
        public BigDecimal spent(String c) { return spent.getOrDefault(c, BigDecimal.ZERO); }
    }

    /** Plain HashMap under concurrent writes can lose entries or corrupt its structure. Never share it unguarded. */
    public static Map<Integer, Integer> unsafeMap() { return new HashMap<>(); }
}
