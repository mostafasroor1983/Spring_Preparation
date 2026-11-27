package com.fintech.problems.p10_order_book;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static com.fintech.problems.p10_order_book.OrderBook.Side.BUY;
import static com.fintech.problems.p10_order_book.OrderBook.Side.SELL;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OrderBookTest {

    final OrderBook book = new OrderBook();
    static BigDecimal p(String s) { return new BigDecimal(s); }

    @Test
    void nonCrossingOrdersRestAndDefineTheSpread() {
        assertThat(book.submit(1, BUY, p("99.00"), 10)).isEmpty();
        assertThat(book.submit(2, SELL, p("101.00"), 10)).isEmpty();
        assertThat(book.bestBid()).contains(p("99.00"));
        assertThat(book.bestAsk()).contains(p("101.00"));
    }

    @Test
    void aggressiveOrderWalksTheBookAtRestingPricesAndRestsTheRemainder() {
        book.submit(1, SELL, p("101.00"), 5);
        book.submit(2, SELL, p("102.00"), 5);
        book.submit(3, SELL, p("105.00"), 5);
        List<OrderBook.Trade> trades = book.submit(10, BUY, p("102.00"), 12);
        assertThat(trades).containsExactly(new OrderBook.Trade(10, 1, p("101.00"), 5), new OrderBook.Trade(10, 2, p("102.00"), 5));
        assertThat(book.bestBid()).contains(p("102.00"));            // 2 units rest at the limit
        assertThat(book.depth(BUY, p("102.00"))).isEqualTo(2);
        assertThat(book.bestAsk()).contains(p("105.00"));
    }

    @Test
    void timePriorityWithinAPriceLevel() {
        book.submit(1, BUY, p("100.00"), 3);
        book.submit(2, BUY, p("100.00"), 3);
        List<OrderBook.Trade> trades = book.submit(3, SELL, p("100.00"), 4);
        assertThat(trades).extracting(OrderBook.Trade::buyOrderId).containsExactly(1L, 2L);
        assertThat(trades).extracting(OrderBook.Trade::quantity).containsExactly(3L, 1L);
        assertThat(book.depth(BUY, p("100.00"))).isEqualTo(2);
    }

    @Test
    void cancelledOrdersNeverTrade() {
        book.submit(1, SELL, p("100.00"), 5);
        book.submit(2, SELL, p("100.00"), 5);
        assertThat(book.cancel(1)).isTrue();
        assertThat(book.cancel(1)).isFalse();
        assertThat(book.submit(3, BUY, p("100.00"), 5)).extracting(OrderBook.Trade::sellOrderId).containsExactly(2L);
        assertThat(book.bestAsk()).isEmpty();
        assertThatThrownBy(() -> book.submit(4, BUY, p("1"), 0)).isInstanceOf(IllegalArgumentException.class);
    }
}
