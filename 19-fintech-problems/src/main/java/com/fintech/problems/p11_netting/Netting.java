package com.fintech.problems.p11_netting;

import java.math.BigDecimal;
import java.util.*;

/**
 * P11: multilateral netting (what a clearing house does at end of day). Gross obligations are collapsed to one net
 * position per participant (sum = 0), then settled with at most n-1 transfers by greedily matching the largest
 * debtor with the largest creditor. Fewer, smaller transfers = less liquidity needed and less settlement risk.
 */
public final class Netting {
    private Netting() {}

    public record Obligation(String from, String to, BigDecimal amount) {}

    /** Positive = net receiver, negative = net payer. */
    public static Map<String, BigDecimal> netPositions(List<Obligation> obligations) {
        Map<String, BigDecimal> net = new TreeMap<>();
        for (Obligation o : obligations) {
            if (o.amount().signum() <= 0) throw new IllegalArgumentException("amounts must be positive");
            net.merge(o.from(), o.amount().negate(), BigDecimal::add);
            net.merge(o.to(), o.amount(), BigDecimal::add);
        }
        return net;
    }

    public static List<Obligation> settle(List<Obligation> obligations) {
        Map<String, BigDecimal> net = netPositions(obligations);
        PriorityQueue<Map.Entry<String, BigDecimal>> payers = new PriorityQueue<>(Comparator.comparing(Map.Entry::getValue)); // most negative first
        PriorityQueue<Map.Entry<String, BigDecimal>> receivers = new PriorityQueue<>((a, b) -> b.getValue().compareTo(a.getValue()));
        net.forEach((k, v) -> {
            if (v.signum() < 0) payers.add(new AbstractMap.SimpleEntry<>(k, v));
            else if (v.signum() > 0) receivers.add(new AbstractMap.SimpleEntry<>(k, v));
        });
        List<Obligation> transfers = new ArrayList<>();
        while (!payers.isEmpty() && !receivers.isEmpty()) {
            var payer = payers.poll();
            var receiver = receivers.poll();
            BigDecimal amount = payer.getValue().negate().min(receiver.getValue());
            transfers.add(new Obligation(payer.getKey(), receiver.getKey(), amount));
            BigDecimal payerLeft = payer.getValue().add(amount), receiverLeft = receiver.getValue().subtract(amount);
            if (payerLeft.signum() != 0) payers.add(new AbstractMap.SimpleEntry<>(payer.getKey(), payerLeft));
            if (receiverLeft.signum() != 0) receivers.add(new AbstractMap.SimpleEntry<>(receiver.getKey(), receiverLeft));
        }
        return transfers;
    }

    public static BigDecimal gross(List<Obligation> obligations) {
        return obligations.stream().map(Obligation::amount).reduce(BigDecimal.ZERO, BigDecimal::add);
    }
}
