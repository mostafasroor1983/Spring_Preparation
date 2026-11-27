package com.fintech.problems.p16_top_k_merchants;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

class TopMerchantsTest {

    @Test
    void topKWithDeterministicTieBreak() {
        var t = new TopMerchants();
        t.record("amazon", new BigDecimal("100")); t.record("ebay", new BigDecimal("50"));
        t.record("zara", new BigDecimal("75"));    t.record("amazon", new BigDecimal("1"));
        t.record("apple", new BigDecimal("75"));   t.record("tiny", new BigDecimal("1"));
        assertThat(t.top(3)).extracting(TopMerchants.Entry::merchant).containsExactly("amazon", "apple", "zara"); // tie -> alphabetical
        assertThat(t.top(10)).hasSize(5);
        assertThat(t.top(0)).isEmpty();
    }

    @Test
    void matchesFullSortOnRandomData() {
        var t = new TopMerchants();
        Map<String, BigDecimal> truth = new HashMap<>();
        Random r = new Random(42);
        for (int i = 0; i < 50_000; i++) {
            String m = "m" + r.nextInt(2_000);
            BigDecimal a = BigDecimal.valueOf(r.nextInt(100_000), 2);
            t.record(m, a);
            truth.merge(m, a, BigDecimal::add);
        }
        var expected = truth.entrySet().stream()
                .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(10).map(Map.Entry::getKey).toList();
        assertThat(t.top(10)).extracting(TopMerchants.Entry::merchant).containsExactlyElementsOf(expected);
    }
}
