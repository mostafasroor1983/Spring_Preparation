package com.fintech.problems.p02_fx_conversion;

import java.math.BigDecimal;
import java.math.MathContext;
import java.math.RoundingMode;
import java.util.Currency;
import java.util.HashMap;
import java.util.Map;

/**
 * P02: convert between currencies with bid/ask quotes, inverse pairs and triangulation through a pivot (USD).
 * Customer sells {@code from} and buys {@code to}: we always apply the side that is worse for the customer, so a
 * round trip can never make money (no arbitrage against ourselves).
 */
public class FxConverter {

    /** Quote for BASE/QUOTE: 1 BASE = bid..ask QUOTE. */
    public record Quote(BigDecimal bid, BigDecimal ask) {
        public Quote {
            if (bid.signum() <= 0 || ask.compareTo(bid) < 0) throw new IllegalArgumentException("need 0 < bid <= ask");
        }
    }

    private static final MathContext MC = MathContext.DECIMAL64;   // 16 digits for intermediates, round only at the end
    private final Map<String, Quote> quotes = new HashMap<>();
    private final String pivot;

    public FxConverter(String pivot) { this.pivot = pivot; }

    public void quote(String base, String quote, Quote q) { quotes.put(base + "/" + quote, q); }

    public BigDecimal convert(BigDecimal amount, String from, String to) {
        int digits = Currency.getInstance(to).getDefaultFractionDigits();
        return rawConvert(amount, from, to).setScale(digits, RoundingMode.HALF_EVEN);
    }

    BigDecimal rawConvert(BigDecimal amount, String from, String to) {
        if (from.equals(to)) return amount;
        Quote direct = quotes.get(from + "/" + to);
        if (direct != null) return amount.multiply(direct.bid(), MC);                  // we buy FROM at our bid
        Quote inverse = quotes.get(to + "/" + from);
        if (inverse != null) return amount.divide(inverse.ask(), MC);                  // we sell TO at our ask
        if (!from.equals(pivot) && !to.equals(pivot)) {
            return rawConvert(rawConvert(amount, from, pivot), pivot, to);             // cross via pivot, no intermediate rounding
        }
        throw new IllegalArgumentException("no rate for " + from + "->" + to);
    }
}
