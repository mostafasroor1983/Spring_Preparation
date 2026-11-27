package com.fintech.problems.p12_fx_arbitrage;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.*;

/**
 * P12: find a currency arbitrage cycle (product of rates > 1). Map each rate r to an edge weight -ln(r):
 * a profitable cycle is a negative-weight cycle, found with Bellman-Ford in O(V*E). Doubles are fine for
 * DETECTION; the candidate is then verified with exact BigDecimal arithmetic before anyone trades on it.
 */
public final class ArbitrageDetector {
    private ArbitrageDetector() {}

    public record Rate(String from, String to, BigDecimal rate) {}

    public static Optional<List<String>> findCycle(List<Rate> rates) {
        List<String> nodes = rates.stream().flatMap(r -> java.util.stream.Stream.of(r.from(), r.to())).distinct().sorted().toList();
        Map<String, Integer> idx = new HashMap<>();
        for (int i = 0; i < nodes.size(); i++) idx.put(nodes.get(i), i);
        int n = nodes.size();
        double[] dist = new double[n];                    // all zero = virtual source connected to every node
        int[] pred = new int[n];
        Arrays.fill(pred, -1);
        int updated = -1;
        for (int i = 0; i < n; i++) {
            updated = -1;
            for (Rate r : rates) {
                int u = idx.get(r.from()), v = idx.get(r.to());
                double w = -Math.log(r.rate().doubleValue());
                if (dist[u] + w < dist[v] - 1e-12) { dist[v] = dist[u] + w; pred[v] = u; updated = v; }
            }
            if (updated == -1) return Optional.empty();   // converged: no negative cycle
        }
        int x = updated;
        for (int i = 0; i < n; i++) x = pred[x];          // walk back n steps to land inside the cycle
        List<String> cycle = new ArrayList<>();
        for (int v = x; ; v = pred[v]) {
            cycle.add(nodes.get(v));
            if (v == x && cycle.size() > 1) break;
        }
        Collections.reverse(cycle);
        return Optional.of(cycle);
    }

    /** Exact product of rates along the cycle (first == last). */
    public static BigDecimal profitFactor(List<String> cycle, List<Rate> rates) {
        BigDecimal f = BigDecimal.ONE;
        for (int i = 0; i + 1 < cycle.size(); i++) {
            String a = cycle.get(i), b = cycle.get(i + 1);
            BigDecimal r = rates.stream().filter(x -> x.from().equals(a) && x.to().equals(b)).findFirst().orElseThrow().rate();
            f = f.multiply(r, MathContext.DECIMAL128);
        }
        return f;
    }
}
