package com.fintech.livecoding.p03_streams;

import com.fintech.livecoding.p03_streams.TransactionStreams.Tx;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;

import static com.fintech.livecoding.p03_streams.TransactionStreams.Type.CREDIT;
import static com.fintech.livecoding.p03_streams.TransactionStreams.Type.DEBIT;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class TransactionStreamsTest {

    static Tx tx(String id, String cust, String merchant, String amt, String ccy, TransactionStreams.Type type, String date, String... tags) {
        return new Tx(id, cust, merchant, new BigDecimal(amt), ccy, type, LocalDate.parse(date), Set.of(tags));
    }

    final List<Tx> txs = List.of(
            tx("t1", "alice", "amazon", "120.00", "EUR", DEBIT, "2025-01-05", "online"),
            tx("t2", "bob", "tesco", "45.50", "GBP", DEBIT, "2025-01-06", "grocery"),
            tx("t3", "alice", "salary", "3000.00", "EUR", CREDIT, "2025-01-31", "income"),
            tx("t4", "carol", "amazon", "120.00", "EUR", DEBIT, "2025-02-01", "online"),
            tx("t5", "alice", "zara", "80.00", "EUR", DEBIT, "2025-02-03", "online", "fashion"),
            tx("t6", "dave", "apple", "999.99", "EUR", DEBIT, "2025-02-10", "online", "electronics"));

    @Test
    void groupingAndReducing() {
        assertThat(TransactionStreams.totalByCurrency(txs)).containsEntry("EUR", new BigDecimal("4319.99")).containsEntry("GBP", new BigDecimal("45.50"));
        assertThat(TransactionStreams.topSpenders(txs, "EUR", 3)).containsExactly("dave", "alice", "carol");
        assertThat(TransactionStreams.netByMonth(txs)).containsExactly(
                java.util.Map.entry(YearMonth.of(2025, 1), new BigDecimal("2834.50")),
                java.util.Map.entry(YearMonth.of(2025, 2), new BigDecimal("-1199.99")));
        assertThat(TransactionStreams.partitionDebits(txs)).containsEntry(true, 5L).containsEntry(false, 1L);
    }

    @Test
    void averagesSearchesAndFlatMap() {
        assertThat(TransactionStreams.averageTicket(txs, "EUR")).contains(new BigDecimal("864.00"));   // 4319.99 / 5 = 863.998, HALF_EVEN to 2 dp
        assertThat(TransactionStreams.averageTicket(txs, "JPY")).isEmpty();
        assertThat(TransactionStreams.firstLarge(txs, new BigDecimal("500"))).map(Tx::id).contains("t3");
        assertThat(TransactionStreams.distinctTags(txs)).containsExactly("electronics", "fashion", "grocery", "income", "online");
        assertThat(TransactionStreams.merchantsPerCustomer(txs).get("alice")).containsExactly("amazon", "salary", "zara");
    }

    @Test
    void duplicateIdsAreADataError() {
        assertThat(TransactionStreams.byId(txs)).hasSize(6);
        assertThatThrownBy(() -> TransactionStreams.byId(List.of(txs.get(0), txs.get(0)))).hasMessageContaining("duplicate");
    }
}
