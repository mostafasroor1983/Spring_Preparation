package com.fintech.problems.p11_netting;

import com.fintech.problems.p11_netting.Netting.Obligation;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;

class NettingTest {

    static Obligation o(String f, String t, String a) { return new Obligation(f, t, new BigDecimal(a)); }

    @Test
    void circularDebtNetsToNothing() {
        var obligations = List.of(o("A", "B", "100"), o("B", "C", "100"), o("C", "A", "100"));
        assertThat(Netting.settle(obligations)).isEmpty();                       // 300 gross -> 0 settled
    }

    @Test
    void netsAndSettlesWithFewTransfers() {
        var obligations = List.of(o("A", "B", "100"), o("B", "A", "40"), o("A", "C", "30"), o("C", "B", "50"), o("D", "A", "10"));
        Map<String, BigDecimal> net = Netting.netPositions(obligations);
        assertThat(net.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add)).isEqualByComparingTo("0");
        List<Obligation> transfers = Netting.settle(obligations);
        assertThat(transfers.size()).isLessThanOrEqualTo(net.size() - 1);
        assertThat(Netting.netPositions(transfers)).isEqualTo(Netting.netPositions(obligations).entrySet().stream()
                .filter(e -> e.getValue().signum() != 0).collect(java.util.stream.Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue, (a, b) -> a, java.util.TreeMap::new)));
        assertThat(Netting.gross(transfers)).isLessThan(Netting.gross(obligations));
    }

    @RepeatedTest(100)
    void settlementPreservesEveryNetPosition() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        List<Obligation> obligations = new ArrayList<>();
        for (int i = 0; i < 30; i++) {
            String a = "P" + r.nextInt(8), b = "P" + r.nextInt(8);
            if (!a.equals(b)) obligations.add(new Obligation(a, b, BigDecimal.valueOf(r.nextLong(1, 100_000), 2)));
        }
        if (obligations.isEmpty()) return;
        var before = Netting.netPositions(obligations);
        var after = Netting.netPositions(Netting.settle(obligations));
        before.forEach((k, v) -> assertThat(after.getOrDefault(k, BigDecimal.ZERO)).isEqualByComparingTo(v));
    }
}
