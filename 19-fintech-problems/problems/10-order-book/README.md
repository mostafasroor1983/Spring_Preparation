# P10: Limit order book matching

**Code:** `src/main/java/com/fintech/problems/p10_order_book/OrderBook.java` · **Test:** `src/test/java/com/fintech/problems/p10_order_book/OrderBookTest.java`

## Problem

Match buy/sell limit orders with price-time priority, supporting partial fills and cancels.

## Approach

Two TreeMaps of price levels (bids descending, asks ascending), FIFO queue per level. An incoming order trades against the best opposite levels while prices cross, at the resting price; the remainder rests. Cancel marks the order and removes it lazily.

## Complexity

Insert O(log L), match O(levels touched + fills), cancel O(1) amortised.

## Edge cases covered by the tests

- partial fills across levels
- time priority at one price
- self-trade prevention (not implemented: mention it)
- BigDecimal prices as map keys (compareTo vs equals!)

## Follow-up questions

- Why do real engines avoid BigDecimal and use long ticks?
- How do you make it fault tolerant? (single-threaded deterministic engine + event-sourced input log, replay)

## How to practise

Delete the body of `OrderBook`, keep the signatures, and make `OrderBookTest` green again in under 30 minutes. Talk through money representation (BigDecimal, minor units, rounding mode) before writing code.
