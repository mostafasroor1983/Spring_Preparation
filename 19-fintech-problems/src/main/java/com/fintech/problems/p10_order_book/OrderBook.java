package com.fintech.problems.p10_order_book;

import java.math.BigDecimal;
import java.util.*;

/**
 * P10: limit order book with price-time priority. Incoming orders match against the best opposite price levels;
 * trades execute at the RESTING order's price; the remainder rests. Bids sorted high->low, asks low->high,
 * FIFO queue per level. Matching O(levels touched), insert O(log levels), cancel O(1) via index + lazy removal.
 */
public class OrderBook {

    public enum Side { BUY, SELL }
    public record Trade(long buyOrderId, long sellOrderId, BigDecimal price, long quantity) {}

    static final class Order {
        final long id; final Side side; final BigDecimal price; long remaining; boolean cancelled;
        Order(long id, Side side, BigDecimal price, long qty) { this.id = id; this.side = side; this.price = price; this.remaining = qty; }
    }

    private final TreeMap<BigDecimal, Deque<Order>> bids = new TreeMap<>(Comparator.reverseOrder());
    private final TreeMap<BigDecimal, Deque<Order>> asks = new TreeMap<>();
    private final Map<Long, Order> live = new HashMap<>();

    public synchronized List<Trade> submit(long id, Side side, BigDecimal price, long qty) {
        if (qty <= 0 || price.signum() <= 0) throw new IllegalArgumentException("qty and price must be > 0");
        if (live.containsKey(id)) throw new IllegalArgumentException("duplicate order id " + id);
        Order in = new Order(id, side, price, qty);
        TreeMap<BigDecimal, Deque<Order>> opposite = side == Side.BUY ? asks : bids;
        List<Trade> trades = new ArrayList<>();
        while (in.remaining > 0 && !opposite.isEmpty()) {
            Map.Entry<BigDecimal, Deque<Order>> best = opposite.firstEntry();
            boolean crosses = side == Side.BUY ? price.compareTo(best.getKey()) >= 0 : price.compareTo(best.getKey()) <= 0;
            if (!crosses) break;
            Deque<Order> level = best.getValue();
            Order resting = level.peekFirst();
            if (resting.cancelled) { level.pollFirst(); if (level.isEmpty()) opposite.pollFirstEntry(); continue; }
            long fill = Math.min(in.remaining, resting.remaining);
            trades.add(side == Side.BUY ? new Trade(in.id, resting.id, resting.price, fill) : new Trade(resting.id, in.id, resting.price, fill));
            in.remaining -= fill;
            resting.remaining -= fill;
            if (resting.remaining == 0) { level.pollFirst(); live.remove(resting.id); }
            if (level.isEmpty()) opposite.pollFirstEntry();
        }
        if (in.remaining > 0) {
            (side == Side.BUY ? bids : asks).computeIfAbsent(price, p -> new ArrayDeque<>()).addLast(in);
            live.put(id, in);
        }
        return trades;
    }

    public synchronized boolean cancel(long id) {
        Order o = live.remove(id);
        if (o == null) return false;
        o.cancelled = true;                                     // lazy removal when it reaches the head of its level
        TreeMap<BigDecimal, Deque<Order>> book = o.side == Side.BUY ? bids : asks;
        Deque<Order> level = book.get(o.price);
        if (level != null && level.stream().allMatch(x -> x.cancelled)) book.remove(o.price);
        return true;
    }

    public synchronized Optional<BigDecimal> bestBid() { return firstLive(bids); }
    public synchronized Optional<BigDecimal> bestAsk() { return firstLive(asks); }

    public synchronized long depth(Side side, BigDecimal price) {
        Deque<Order> level = (side == Side.BUY ? bids : asks).get(price);
        return level == null ? 0 : level.stream().filter(o -> !o.cancelled).mapToLong(o -> o.remaining).sum();
    }

    private static Optional<BigDecimal> firstLive(TreeMap<BigDecimal, Deque<Order>> book) {
        for (var e : book.entrySet()) if (e.getValue().stream().anyMatch(o -> !o.cancelled)) return Optional.of(e.getKey());
        return Optional.empty();
    }
}
