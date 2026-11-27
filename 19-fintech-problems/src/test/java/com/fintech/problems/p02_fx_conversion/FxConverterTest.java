package com.fintech.problems.p02_fx_conversion;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class FxConverterTest {

    FxConverter fx;

    @BeforeEach
    void rates() {
        fx = new FxConverter("USD");
        fx.quote("EUR", "USD", new FxConverter.Quote(new BigDecimal("1.0850"), new BigDecimal("1.0852")));
        fx.quote("GBP", "USD", new FxConverter.Quote(new BigDecimal("1.2700"), new BigDecimal("1.2703")));
        fx.quote("USD", "JPY", new FxConverter.Quote(new BigDecimal("149.50"), new BigDecimal("149.55")));
    }

    @Test
    void directInverseAndCross() {
        assertThat(fx.convert(new BigDecimal("100.00"), "EUR", "USD")).isEqualByComparingTo("108.50");   // bid
        assertThat(fx.convert(new BigDecimal("108.52"), "USD", "EUR")).isEqualByComparingTo("100.00");   // divide by ask
        assertThat(fx.convert(new BigDecimal("100.00"), "EUR", "JPY")).isEqualByComparingTo("16221");    // 108.50 * 149.50, JPY 0 dp
        assertThat(fx.convert(new BigDecimal("100.00"), "GBP", "EUR")).isEqualByComparingTo("117.03");   // 127.00 / 1.0852
        assertThat(fx.convert(new BigDecimal("5.00"), "EUR", "EUR")).isEqualByComparingTo("5.00");
    }

    @Test
    void roundTripNeverGainsMoney() {
        BigDecimal start = new BigDecimal("1000.00");
        BigDecimal back = fx.convert(fx.convert(start, "EUR", "GBP"), "GBP", "EUR");
        assertThat(back).isLessThan(start);   // the spread is the price; a gain would be an arbitrage against us
    }

    @Test
    void unknownPairFailsLoudly() {
        assertThatThrownBy(() -> fx.convert(BigDecimal.ONE, "CHF", "SEK")).hasMessageContaining("no rate");
        assertThatThrownBy(() -> new FxConverter.Quote(new BigDecimal("1.1"), new BigDecimal("1.0"))).isInstanceOf(IllegalArgumentException.class);
    }
}
