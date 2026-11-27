package com.fintech.problems.p13_bitemporal_balance;

import com.fintech.problems.p13_bitemporal_balance.BitemporalBalance.Posting;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;

class BitemporalBalanceTest {

    static Instant day(int d) { return Instant.parse(String.format("2025-03-%02dT12:00:00Z", d)); }
    static BigDecimal m(String s) { return new BigDecimal(s); }

    @Test
    void pointInTimeBalances() {
        var b = new BitemporalBalance();
        b.post(new Posting(day(1), day(1), m("100.00")));
        b.post(new Posting(day(3), day(3), m("-30.00")));
        b.post(new Posting(day(5), day(5), m("50.00")));
        assertThat(b.balanceAt(day(1).minusSeconds(1))).isEqualByComparingTo("0");
        assertThat(b.balanceAt(day(2))).isEqualByComparingTo("100.00");
        assertThat(b.balanceAt(day(3))).isEqualByComparingTo("70.00");   // inclusive
        assertThat(b.balanceAt(day(30))).isEqualByComparingTo("120.00");
    }

    @Test
    void backdatedCorrectionChangesHistoryButPastReportsAreReproducible() {
        var b = new BitemporalBalance();
        b.post(new Posting(day(1), day(1), m("100.00")));
        b.post(new Posting(day(3), day(3), m("-30.00")));
        BigDecimal reportedOnDay4 = b.balanceAt(day(2), day(4));          // the month-end statement we sent
        // On day 10 ops discover a fee that should have been booked on day 2
        b.post(new Posting(day(2), day(10), m("-5.00")));

        assertThat(b.balanceAt(day(2))).isEqualByComparingTo("95.00");                        // corrected view
        assertThat(b.balanceAt(day(2), day(4))).isEqualByComparingTo(reportedOnDay4).isEqualByComparingTo("100.00"); // what we said then
        assertThat(b.balanceAt(day(30), day(30))).isEqualByComparingTo(b.balanceAt(day(30)));
    }
}
