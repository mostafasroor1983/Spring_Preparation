package com.fintech.problems.p01_money_allocation;

import java.math.BigDecimal;
import java.math.BigInteger;
import java.util.*;

/** P01: split money by ratios without losing or creating a cent (largest-remainder method). */
public final class MoneyAllocator {
    private MoneyAllocator() {}

    public static List<BigDecimal> split(BigDecimal total, int parts, int scale) {
        return allocate(total, Collections.nCopies(parts, 1), scale);
    }

    public static List<BigDecimal> allocate(BigDecimal total, List<Integer> ratios, int scale) {
        if (ratios.isEmpty() || ratios.stream().anyMatch(r -> r < 0)) throw new IllegalArgumentException("ratios must be non-negative and non-empty");
        long ratioSum = ratios.stream().mapToLong(Integer::longValue).sum();
        if (ratioSum == 0) throw new IllegalArgumentException("ratios sum to zero");
        BigInteger units = total.setScale(scale, java.math.RoundingMode.UNNECESSARY).unscaledValue(); // throws if total has more decimals
        int sign = units.signum();
        units = units.abs();

        BigInteger[] shares = new BigInteger[ratios.size()];
        BigInteger[] remainders = new BigInteger[ratios.size()];
        BigInteger allocated = BigInteger.ZERO;
        for (int i = 0; i < ratios.size(); i++) {
            BigInteger[] qr = units.multiply(BigInteger.valueOf(ratios.get(i))).divideAndRemainder(BigInteger.valueOf(ratioSum));
            shares[i] = qr[0];
            remainders[i] = qr[1];
            allocated = allocated.add(qr[0]);
        }
        int leftover = units.subtract(allocated).intValueExact();     // < number of parts
        Integer[] order = new Integer[ratios.size()];
        for (int i = 0; i < order.length; i++) order[i] = i;
        Arrays.sort(order, (a, b) -> {
            int c = remainders[b].compareTo(remainders[a]);           // largest remainder first
            return c != 0 ? c : Integer.compare(a, b);                 // deterministic tie-break: earlier party
        });
        for (int k = 0; k < leftover; k++) shares[order[k]] = shares[order[k]].add(BigInteger.ONE);

        List<BigDecimal> out = new ArrayList<>(shares.length);
        for (BigInteger s : shares) out.add(new BigDecimal(sign < 0 ? s.negate() : s, scale));
        return out;
    }
}
