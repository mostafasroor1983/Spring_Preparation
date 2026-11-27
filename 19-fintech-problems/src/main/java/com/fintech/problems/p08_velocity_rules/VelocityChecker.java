package com.fintech.problems.p08_velocity_rules;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.concurrent.ConcurrentHashMap;

/**
 * P08: fraud velocity rule: per card, at most N authorisations and at most X total amount in a sliding window.
 * Sliding window per key with a deque of (time, amount): O(1) amortised per check, memory bounded by N per card.
 */
public class VelocityChecker {

    public record Decision(boolean allowed, String reason) {}
    private record Event(long atMillis, BigDecimal amount) {}
    private static final class Window { final Deque<Event> events = new ArrayDeque<>(); BigDecimal total = BigDecimal.ZERO; }

    private final int maxCount;
    private final BigDecimal maxAmount;
    private final Duration window;
    private final Clock clock;
    private final ConcurrentHashMap<String, Window> byCard = new ConcurrentHashMap<>();

    public VelocityChecker(int maxCount, BigDecimal maxAmount, Duration window, Clock clock) {
        this.maxCount = maxCount;
        this.maxAmount = maxAmount;
        this.window = window;
        this.clock = clock;
    }

    public Decision check(String cardToken, BigDecimal amount) {
        long now = clock.millis();
        Decision[] out = new Decision[1];
        byCard.compute(cardToken, (k, w) -> {                     // per-key atomic: concurrent auths on one card serialise
            if (w == null) w = new Window();
            while (!w.events.isEmpty() && w.events.peekFirst().atMillis() <= now - window.toMillis()) {
                w.total = w.total.subtract(w.events.pollFirst().amount());
            }
            if (w.events.size() + 1 > maxCount) out[0] = new Decision(false, "COUNT_EXCEEDED");
            else if (w.total.add(amount).compareTo(maxAmount) > 0) out[0] = new Decision(false, "AMOUNT_EXCEEDED");
            else {
                w.events.addLast(new Event(now, amount));             // only APPROVED attempts consume the budget
                w.total = w.total.add(amount);
                out[0] = new Decision(true, "OK");
            }
            return w;
        });
        return out[0];
    }
}
