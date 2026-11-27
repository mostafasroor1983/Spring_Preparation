package com.fintech.problems.p13_bitemporal_balance;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

/**
 * P13: "What was the balance at time T?" and, for audits, "what did we BELIEVE it was at T, as known on date K?".
 * Two time axes: value time (when money moved) and record time (when we learned it). Backdated corrections change
 * history going forward but must not change past reports: the bitemporal query reproduces any report ever issued.
 * Current-knowledge queries use prefix sums + binary search: O(log n).
 */
public class BitemporalBalance {

    public record Posting(Instant valueTime, Instant recordedAt, BigDecimal amount) {}

    private final List<Posting> byValueTime = new ArrayList<>();
    private BigDecimal[] prefix = new BigDecimal[0];
    private boolean dirty;

    public synchronized void post(Posting p) {
        int i = upperBound(p.valueTime());
        byValueTime.add(i, p);                    // keep sorted by value time (stable for equal times)
        dirty = true;                             // a backdated insert invalidates later prefix sums
    }

    /** Balance at value time {@code t} with everything we know now. */
    public synchronized BigDecimal balanceAt(Instant t) {
        if (dirty) rebuild();
        int n = upperBound(t);
        return n == 0 ? BigDecimal.ZERO : prefix[n - 1];
    }

    /** Balance at value time {@code t} as it was known at {@code knownAt}: O(n), used for audits/report replays. */
    public synchronized BigDecimal balanceAt(Instant t, Instant knownAt) {
        return byValueTime.stream()
                .filter(p -> !p.valueTime().isAfter(t) && !p.recordedAt().isAfter(knownAt))
                .map(Posting::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    private void rebuild() {
        prefix = new BigDecimal[byValueTime.size()];
        BigDecimal run = BigDecimal.ZERO;
        for (int i = 0; i < prefix.length; i++) { run = run.add(byValueTime.get(i).amount()); prefix[i] = run; }
        dirty = false;
    }

    /** index of the first posting with valueTime > t */
    private int upperBound(Instant t) {
        int lo = 0, hi = byValueTime.size();
        while (lo < hi) {
            int mid = (lo + hi) >>> 1;
            if (byValueTime.get(mid).valueTime().isAfter(t)) hi = mid; else lo = mid + 1;
        }
        return lo;
    }

    static Comparator<Posting> order() { return Comparator.comparing(Posting::valueTime); }
}
