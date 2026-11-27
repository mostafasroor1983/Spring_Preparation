package com.fintech.problems.p12_fx_arbitrage;

import com.fintech.problems.p12_fx_arbitrage.ArbitrageDetector.Rate;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ArbitrageDetectorTest {

    static Rate r(String f, String t, String x) { return new Rate(f, t, new BigDecimal(x)); }

    final List<Rate> consistent = List.of(
            r("USD", "EUR", "0.92"), r("EUR", "USD", "1.08"),
            r("USD", "GBP", "0.79"), r("GBP", "USD", "1.26"),
            r("EUR", "GBP", "0.855"), r("GBP", "EUR", "1.16"));

    @Test
    void consistentMarketHasNoArbitrage() {
        assertThat(ArbitrageDetector.findCycle(consistent)).isEmpty();
    }

    @Test
    void mispricedRateCreatesAProfitableCycle() {
        List<Rate> rates = new ArrayList<>(consistent);
        rates.removeIf(x -> x.from().equals("GBP") && x.to().equals("EUR"));
        rates.add(r("GBP", "EUR", "1.20"));                                   // stale quote from one venue
        var cycle = ArbitrageDetector.findCycle(rates).orElseThrow();
        assertThat(cycle.get(0)).isEqualTo(cycle.get(cycle.size() - 1));
        assertThat(ArbitrageDetector.profitFactor(cycle, rates)).isGreaterThan(BigDecimal.ONE); // verified exactly
    }
}
