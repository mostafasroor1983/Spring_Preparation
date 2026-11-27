package com.fintech.problems.p18_tiered_pricing;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * P18: merchant fee for a monthly volume under two common models.
 * Marginal ("graduated", like tax brackets): each slice of volume is charged its own tier rate. Continuous.
 * Volume ("all-units"): the whole volume is charged the rate of the tier it lands in. Has CLIFFS: processing one
 * more euro can reduce the total fee, which merchants will exploit, so finance must know which one they sell.
 */
public final class TieredPricing {
    private TieredPricing() {}

    /** upTo = null means unbounded (last tier). Tiers must be ascending. */
    public record Tier(BigDecimal upTo, BigDecimal rate) {}

    public static final List<Tier> STANDARD = List.of(
            new Tier(new BigDecimal("10000"), new BigDecimal("0.015")),
            new Tier(new BigDecimal("100000"), new BigDecimal("0.010")),
            new Tier(null, new BigDecimal("0.005")));

    public static BigDecimal marginal(BigDecimal volume, List<Tier> tiers) {
        BigDecimal fee = BigDecimal.ZERO, lower = BigDecimal.ZERO;
        for (Tier t : tiers) {
            if (volume.compareTo(lower) <= 0) break;
            BigDecimal upper = t.upTo() == null ? volume : volume.min(t.upTo());
            fee = fee.add(upper.subtract(lower).multiply(t.rate()));
            if (t.upTo() == null) break;
            lower = t.upTo();
        }
        return fee.setScale(2, RoundingMode.HALF_EVEN);
    }

    public static BigDecimal volume(BigDecimal volume, List<Tier> tiers) {
        for (Tier t : tiers) {
            if (t.upTo() == null || volume.compareTo(t.upTo()) <= 0) return volume.multiply(t.rate()).setScale(2, RoundingMode.HALF_EVEN);
        }
        throw new IllegalStateException("tiers must end with an unbounded tier");
    }
}
