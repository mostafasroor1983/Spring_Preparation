package com.fintech.livecoding;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

class BankTest {

    Bank bank;

    @BeforeEach
    void open() {
        bank = new Bank();
        bank.open("A", new BigDecimal("100.00"));
        bank.open("B", new BigDecimal("50.00"));
    }

    @Test
    void happyPathWithJournal() {
        var r = bank.transfer("t1", "A", "B", new BigDecimal("30.00"));
        assertThat(r.status()).isEqualTo(Bank.Status.COMPLETED);
        assertThat(bank.balance("A")).isEqualByComparingTo("70.00");
        assertThat(bank.balance("B")).isEqualByComparingTo("80.00");
        assertThat(bank.journal()).extracting(Bank.Entry::delta).usingElementComparator(BigDecimal::compareTo)
                .containsExactly(new BigDecimal("-30.00"), new BigDecimal("30.00"));
    }

    @Test
    void validationAndIdempotency() {
        assertThat(bank.transfer("t2", "A", "B", new BigDecimal("100.01")).reason()).isEqualTo("INSUFFICIENT_FUNDS");
        assertThat(bank.transfer("t3", "A", "A", BigDecimal.ONE).reason()).isEqualTo("SAME_ACCOUNT");
        assertThat(bank.transfer("t4", "A", "Z", BigDecimal.ONE).reason()).isEqualTo("UNKNOWN_ACCOUNT");
        assertThat(bank.transfer("t5", "A", "B", new BigDecimal("-1")).reason()).isEqualTo("INVALID_AMOUNT");
        assertThat(bank.transfer("t6", "A", "B", new BigDecimal("0.001")).reason()).isEqualTo("INVALID_AMOUNT");

        bank.transfer("t7", "A", "B", BigDecimal.TEN);
        assertThat(bank.transfer("t7", "A", "B", BigDecimal.TEN).status()).isEqualTo(Bank.Status.COMPLETED);
        assertThat(bank.balance("A")).isEqualByComparingTo("90.00");                 // replay did not move money twice
        assertThat(bank.journal()).hasSize(2);
    }

    @Test
    void concurrentOppositeTransfersConserveMoneyWithoutDeadlock() throws Exception {
        for (int i = 0; i < 10; i++) bank.open("X" + i, new BigDecimal("1000.00"));
        BigDecimal before = bank.totalMoney();
        ExecutorService pool = Executors.newFixedThreadPool(16);
        List<Future<?>> fs = new ArrayList<>();
        for (int t = 0; t < 16; t++) {
            fs.add(pool.submit(() -> {
                ThreadLocalRandom r = ThreadLocalRandom.current();
                for (int i = 0; i < 5_000; i++) {
                    String a = "X" + r.nextInt(10), b = "X" + r.nextInt(10);
                    bank.transfer(UUID.randomUUID().toString(), a, b, BigDecimal.valueOf(r.nextInt(1, 5000), 2));
                }
            }));
        }
        for (Future<?> f : fs) f.get(60, TimeUnit.SECONDS);
        pool.shutdown();
        assertThat(bank.totalMoney()).isEqualByComparingTo(before);
        for (int i = 0; i < 10; i++) assertThat(bank.balance("X" + i).signum()).isGreaterThanOrEqualTo(0);
    }

    @Test
    void concurrentReplaysOfOneTransferIdMoveMoneyOnce() throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(8);
        CountDownLatch go = new CountDownLatch(1);
        for (int i = 0; i < 50; i++) pool.submit(() -> { go.await(); return bank.transfer("same", "A", "B", new BigDecimal("1.00")); });
        go.countDown();
        pool.shutdown();
        pool.awaitTermination(10, TimeUnit.SECONDS);
        assertThat(bank.balance("A")).isEqualByComparingTo("99.00");
    }
}
