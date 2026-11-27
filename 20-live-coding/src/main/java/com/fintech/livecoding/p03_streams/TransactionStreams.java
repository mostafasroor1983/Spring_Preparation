package com.fintech.livecoding.p03_streams;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Task 3 (25 min): the stream questions that come up every time, on payment data. BigDecimal throughout. */
public final class TransactionStreams {
    private TransactionStreams() {}

    public enum Type { DEBIT, CREDIT }
    public record Tx(String id, String customer, String merchant, BigDecimal amount, String currency, Type type, LocalDate date, Set<String> tags) {}

    /** Sum per currency (never add EUR to USD). */
    public static Map<String, BigDecimal> totalByCurrency(List<Tx> txs) {
        return txs.stream().collect(Collectors.groupingBy(Tx::currency, TreeMap::new,
                Collectors.reducing(BigDecimal.ZERO, Tx::amount, BigDecimal::add)));
    }

    /** Top-n customers by debit spend in one currency, ties broken by name. */
    public static List<String> topSpenders(List<Tx> txs, String currency, int n) {
        return txs.stream()
                .filter(t -> t.type() == Type.DEBIT && t.currency().equals(currency))
                .collect(Collectors.groupingBy(Tx::customer, Collectors.reducing(BigDecimal.ZERO, Tx::amount, BigDecimal::add)))
                .entrySet().stream()
                .sorted(Map.Entry.<String, BigDecimal>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .limit(n).map(Map.Entry::getKey).toList();
    }

    /** Net flow (credits - debits) per month, months in order. */
    public static SortedMap<YearMonth, BigDecimal> netByMonth(List<Tx> txs) {
        return txs.stream().collect(Collectors.groupingBy(t -> YearMonth.from(t.date()), TreeMap::new,
                Collectors.reducing(BigDecimal.ZERO, t -> t.type() == Type.CREDIT ? t.amount() : t.amount().negate(), BigDecimal::add)));
    }

    /** Debits vs credits counts in one pass. */
    public static Map<Boolean, Long> partitionDebits(List<Tx> txs) {
        return txs.stream().collect(Collectors.partitioningBy(t -> t.type() == Type.DEBIT, Collectors.counting()));
    }

    /** Average ticket size, scale 2, for one currency. */
    public static Optional<BigDecimal> averageTicket(List<Tx> txs, String currency) {
        List<BigDecimal> amounts = txs.stream().filter(t -> t.currency().equals(currency)).map(Tx::amount).toList();
        if (amounts.isEmpty()) return Optional.empty();
        return Optional.of(amounts.stream().reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(amounts.size()), 2, java.math.RoundingMode.HALF_EVEN));
    }

    /** First transaction above a threshold in date order (short-circuits). */
    public static Optional<Tx> firstLarge(List<Tx> txs, BigDecimal threshold) {
        return txs.stream().sorted(Comparator.comparing(Tx::date).thenComparing(Tx::id))
                .filter(t -> t.amount().compareTo(threshold) > 0).findFirst();
    }

    /** All distinct tags across transactions, sorted (flatMap). */
    public static List<String> distinctTags(List<Tx> txs) {
        return txs.stream().flatMap(t -> t.tags().stream()).distinct().sorted().toList();
    }

    /** Index by id; duplicates are a data error, so fail rather than silently keep one. */
    public static Map<String, Tx> byId(List<Tx> txs) {
        return txs.stream().collect(Collectors.toMap(Tx::id, Function.identity(),
                (a, b) -> { throw new IllegalStateException("duplicate transaction id " + a.id()); }, LinkedHashMap::new));
    }

    /** Merchants per customer, as sorted sets (groupingBy + mapping). */
    public static Map<String, SortedSet<String>> merchantsPerCustomer(List<Tx> txs) {
        return txs.stream().collect(Collectors.groupingBy(Tx::customer, TreeMap::new,
                Collectors.mapping(Tx::merchant, Collectors.toCollection(TreeSet::new))));
    }
}
