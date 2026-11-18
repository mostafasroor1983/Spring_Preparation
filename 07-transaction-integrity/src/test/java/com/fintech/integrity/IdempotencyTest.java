package com.fintech.integrity;

import com.fintech.integrity.idempotency.IdempotencyExceptions;
import com.fintech.integrity.idempotency.IdempotencyRecordRepository;
import com.fintech.integrity.idempotency.IdempotencyService;
import com.fintech.integrity.idempotency.TransferFacade;
import com.fintech.integrity.idempotency.TransferFacade.TransferRequest;
import com.fintech.integrity.idempotency.TransferFacade.TransferResult;
import com.fintech.integrity.ledger.AccountType;
import com.fintech.integrity.ledger.InsufficientFundsException;
import com.fintech.integrity.ledger.JournalEntryRepository;
import com.fintech.integrity.ledger.LedgerService;
import com.fintech.integrity.ledger.PostingCommand;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;

import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
class IdempotencyTest {

    @Autowired TransferFacade transfers;
    @Autowired LedgerService ledger;
    @Autowired IdempotencyService idempotency;
    @Autowired IdempotencyRecordRepository keys;
    @Autowired JournalEntryRepository journals;

    String a, b;

    @BeforeEach
    void fund() {
        String run = UUID.randomUUID().toString().substring(0, 8);
        String cash = ledger.open("CASH:" + run, AccountType.ASSET).getCode();
        a = ledger.open("WALLET:A-" + run, AccountType.LIABILITY).getCode();
        b = ledger.open("WALLET:B-" + run, AccountType.LIABILITY).getCode();
        ledger.post("fund-" + run, "fund", List.of(PostingCommand.debit(cash, new BigDecimal("1000")), PostingCommand.credit(a, new BigDecimal("1000"))), "test");
    }

    @Test
    void replayWithSameKeyReturnsStoredResponseWithoutSecondEffect() {
        String key = "idem-" + UUID.randomUUID();
        TransferRequest req = new TransferRequest(a, b, new BigDecimal("10"));
        TransferResult first = transfers.transfer(key, req, "alice");
        TransferResult replay = transfers.transfer(key, req, "alice");
        assertThat(replay).isEqualTo(first);
        assertThat(ledger.balance(b)).isEqualByComparingTo("10");
        assertThat(journals.findByIdempotencyKey(key)).isPresent();
    }

    @Test
    void sameKeyDifferentPayloadIsRejected() {
        String key = "idem-" + UUID.randomUUID();
        transfers.transfer(key, new TransferRequest(a, b, new BigDecimal("10")), "alice");
        assertThatThrownBy(() -> transfers.transfer(key, new TransferRequest(a, b, new BigDecimal("11")), "alice"))
                .isInstanceOf(IdempotencyExceptions.PayloadMismatchException.class);
        assertThat(ledger.balance(b)).isEqualByComparingTo("10");
    }

    @Test
    void concurrentDuplicatesProduceExactlyOneEffect() throws Exception {
        String key = "idem-" + UUID.randomUUID();
        TransferRequest req = new TransferRequest(a, b, new BigDecimal("7"));
        int n = 12;
        ExecutorService pool = Executors.newFixedThreadPool(n);
        CountDownLatch go = new CountDownLatch(1);
        AtomicInteger ok = new AtomicInteger(), inProgress = new AtomicInteger();
        List<Future<?>> fs = new ArrayList<>();
        for (int i = 0; i < n; i++) {
            fs.add(pool.submit(() -> {
                go.await();
                try {
                    transfers.transfer(key, req, "bot");
                    ok.incrementAndGet();
                } catch (IdempotencyExceptions.InProgressException e) {
                    inProgress.incrementAndGet();      // client would retry after a short delay
                }
                return null;
            }));
        }
        go.countDown();
        for (Future<?> f : fs) f.get(30, TimeUnit.SECONDS);
        pool.shutdown();

        assertThat(ok.get() + inProgress.get()).isEqualTo(n);
        assertThat(ok.get()).isGreaterThanOrEqualTo(1);
        assertThat(ledger.balance(b)).isEqualByComparingTo("7");                  // the effect happened once
        assertThat(journals.findAll().stream().filter(j -> j.getIdempotencyKey().equals(key)).count()).isEqualTo(1);
    }

    @Test
    void failureInjection_operationFailureReleasesTheKeySoRetryCanSucceed() {
        String key = "idem-" + UUID.randomUUID();
        // First attempt fails inside the business operation (overdraft) -> key must not stay reserved.
        assertThatThrownBy(() -> transfers.transfer(key, new TransferRequest(a, b, new BigDecimal("5000")), "alice"))
                .isInstanceOf(InsufficientFundsException.class);
        assertThat(keys.findById(key)).isEmpty();

        // Client fixes the amount and retries with the same key: allowed, because nothing was completed.
        TransferResult ok = transfers.transfer(key, new TransferRequest(a, b, new BigDecimal("5")), "alice");
        assertThat(ok.amount()).isEqualByComparingTo("5");
        assertThat(keys.findById(key)).isPresent();
    }

    @Test
    void genericIdempotentExecutionStoresTypedResponse() {
        String key = "idem-" + UUID.randomUUID();
        AtomicInteger calls = new AtomicInteger();
        Map<String, Object> req = Map.of("x", 1);
        Integer r1 = idempotency.execute(key, req, Integer.class, () -> calls.incrementAndGet() * 42);
        Integer r2 = idempotency.execute(key, req, Integer.class, () -> calls.incrementAndGet() * 42);
        assertThat(r1).isEqualTo(42).isEqualTo(r2);
        assertThat(calls.get()).isEqualTo(1);
    }
}
