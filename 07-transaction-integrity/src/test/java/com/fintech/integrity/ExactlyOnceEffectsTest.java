package com.fintech.integrity;

import com.fintech.integrity.p06_effects.EffectProcessor;
import com.fintech.integrity.p06_effects.EffectProcessor.PaymentReceived;
import com.fintech.integrity.p03_ledger.AccountType;
import com.fintech.integrity.p03_ledger.LedgerService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
class ExactlyOnceEffectsTest {

    @Autowired EffectProcessor processor;
    @Autowired LedgerService ledger;

    String wallet;

    @BeforeEach
    void setup() {
        ledger.open("CASH:PSP", AccountType.ASSET);
        wallet = ledger.open("WALLET:" + UUID.randomUUID().toString().substring(0, 8), AccountType.LIABILITY).getCode();
    }

    @Test
    void redeliveredMessageIsAppliedOnce() {
        PaymentReceived msg = new PaymentReceived("m-" + UUID.randomUUID(), wallet, new BigDecimal("25"));
        assertThat(processor.handle(msg)).isTrue();
        assertThat(processor.handle(msg)).isFalse();
        assertThat(processor.handle(msg)).isFalse();
        assertThat(ledger.balance(wallet)).isEqualByComparingTo("25");
    }

    @Test
    void concurrentRedeliveriesStillApplyOnce() throws Exception {
        PaymentReceived msg = new PaymentReceived("m-" + UUID.randomUUID(), wallet, new BigDecimal("3"));
        int n = 10;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch go = new CountDownLatch(1);
        List<Future<Boolean>> results = new ArrayList<>();
        for (int i = 0; i < n; i++) results.add(pool.submit(() -> { go.await(); return processor.handle(msg); }));
        go.countDown();
        int applied = 0;
        for (Future<Boolean> f : results) if (f.get(30, TimeUnit.SECONDS)) applied++;
        pool.shutdown();
        assertThat(applied).isEqualTo(1);
        assertThat(ledger.balance(wallet)).isEqualByComparingTo("3");
    }

    @Test
    void failureInjection_crashAfterEffectBeforeAckIsSafeBecauseEffectAndDedupCommitTogether() {
        // Simulate: effect committed, consumer dies before acking, broker redelivers.
        PaymentReceived msg = new PaymentReceived("m-" + UUID.randomUUID(), wallet, new BigDecimal("8"));
        processor.handle(msg);                 // "crash" happens after this returns, before offset commit
        assertThat(processor.handle(msg)).isFalse();   // redelivery is a no-op
        assertThat(ledger.balance(wallet)).isEqualByComparingTo("8");
    }
}
