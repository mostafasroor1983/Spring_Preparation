package com.fintech.observability.p03_slo;

import java.util.List;

/**
 * Multi-window, multi-burn-rate alerting (Google SRE workbook, ch. 5). Page when the budget burns fast in BOTH a
 * long window (significance: it is real) and a short window (recency: it is still happening, so the alert resets
 * quickly after a fix). For a 30-day SLO:
 * <pre>
 *   PAGE   : burn >= 14.4 over 1h  AND over 5m    (2 % of the monthly budget gone in an hour)
 *   PAGE   : burn >= 6    over 6h  AND over 30m   (5 % in 6 hours)
 *   TICKET : burn >= 1    over 3d  AND over 6h    (10 % in 3 days)
 * </pre>
 * Input is one sample per minute, newest last.
 */
public class BurnRateAlerter {

    public enum Level { NONE, TICKET, PAGE }
    public record MinuteSample(long good, long bad) {}

    private final Slo slo;

    public BurnRateAlerter(Slo slo) { this.slo = slo; }

    public Level evaluate(List<MinuteSample> perMinute) {
        if (both(perMinute, 60, 5, 14.4) || both(perMinute, 360, 30, 6)) return Level.PAGE;
        if (both(perMinute, 3 * 24 * 60, 360, 1)) return Level.TICKET;
        return Level.NONE;
    }

    public double burnRate(List<MinuteSample> perMinute, int lastMinutes) {
        long good = 0, bad = 0;
        for (int i = Math.max(0, perMinute.size() - lastMinutes); i < perMinute.size(); i++) {
            good += perMinute.get(i).good();
            bad += perMinute.get(i).bad();
        }
        return slo.burnRate(good, bad);
    }

    private boolean both(List<MinuteSample> s, int longWin, int shortWin, double threshold) {
        return burnRate(s, longWin) >= threshold && burnRate(s, shortWin) >= threshold;
    }
}
