package com.fintech.integrity;

import com.fintech.integrity.p05_idempotency.IdempotencyExceptions;
import com.fintech.integrity.p05_idempotency.IdempotencyRecordRepository;
import com.fintech.integrity.p05_idempotency.IdempotencyService;
import com.fintech.integrity.p05_idempotency.TransferFacade;
import com.fintech.integrity.p05_idempotency.TransferFacade.TransferRequest;
import com.fintech.integrity.p05_idempotency.TransferFacade.TransferResult;
import com.fintech.integrity.p03_ledger.AccountType;
import com.fintech.integrity.p03_ledger.InsufficientFundsException;
import com.fintech.integrity.p03_ledger.JournalEntryRepository;
import com.fintech.integrity.p03_ledger.LedgerService;
import com.fintech.integrity.p03_ledger.PostingCommand;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import com.fintech.integrity.p05_idempotency.IdempotencyRecord;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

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

    // ---- reservation ownership: crash after reserve, slow attempt taken over, in-doubt commit ----

    @Autowired JdbcTemplate jdbc;

    private String postOne(String journalKey) {
        ledger.post(journalKey, "transfer", List.of(PostingCommand.debit(a, BigDecimal.ONE), PostingCommand.credit(b, BigDecimal.ONE)), "test");
        return journalKey;
    }

    @Test
    void failureInjection_crashAfterReserveDoesNotBlockTheKeyForever() {
        Map<String, Object> req = Map.of("transfer", "a->b", "amount", 1);
        idempotency.execute("probe-" + UUID.randomUUID(), req, String.class, () -> "probe");   // learn the stored hash of req
        String hash = jdbc.queryForObject("select request_hash from idempotency_keys where response_body = ?", String.class, "\"probe\"");

        // A previous attempt reserved the key and the process died: IN_PROGRESS, owned by nobody alive, an hour old.
        String key = "idem-" + UUID.randomUUID();
        Timestamp anHourAgo = Timestamp.from(Instant.now().minus(Duration.ofHours(1)));
        jdbc.update("insert into idempotency_keys(idem_key, request_hash, status, created_at, owner_token, reserved_at) values (?,?,?,?,?,?)",
                key, hash, "IN_PROGRESS", anHourAgo, "crashed-attempt", anHourAgo);

        String result = idempotency.execute(key, req, String.class, () -> postOne("j-" + UUID.randomUUID()));
        assertThat(ledger.balance(b)).isEqualByComparingTo("1");
        assertThat(idempotency.execute(key, req, String.class, () -> postOne("j-" + UUID.randomUUID()))).isEqualTo(result); // replay
        assertThat(ledger.balance(b)).isEqualByComparingTo("1");
    }

    @Test
    void freshInProgressReservationIsStillRejectedWith409() {
        Map<String, Object> req = Map.of("transfer", "fresh");
        String key = "idem-" + UUID.randomUUID();
        CountDownLatch inside = new CountDownLatch(1), release = new CountDownLatch(1);
        CompletableFuture<String> first = CompletableFuture.supplyAsync(() -> idempotency.execute(key, req, String.class, () -> {
            inside.countDown();
            await(release);
            return "first";
        }));
        try {
            await(inside);
            assertThatThrownBy(() -> idempotency.execute(key, req, String.class, () -> "second"))
                    .isInstanceOf(IdempotencyExceptions.InProgressException.class);
        } finally {
            release.countDown();
        }
        assertThat(first.join()).isEqualTo("first");
    }

    @Test
    void failureInjection_slowAttemptThatLostItsReservationRollsBackItsEffect() throws Exception {
        Map<String, Object> req = Map.of("transfer", "slow");
        String key = "idem-" + UUID.randomUUID();
        CountDownLatch inside = new CountDownLatch(1), release = new CountDownLatch(1);
        CompletableFuture<String> slow = CompletableFuture.supplyAsync(() -> idempotency.execute(key, req, String.class, () -> {
            inside.countDown();
            await(release);                                    // stalls (GC pause, slow downstream) without holding locks...
            return postOne("slow-" + UUID.randomUUID());       // ...then writes its effect in its still-open transaction
        }));
        await(inside);
        // The slow attempt outlives the in-progress timeout (simulated by ageing its reservation)...
        jdbc.update("update idempotency_keys set reserved_at = ? where idem_key = ?", Timestamp.from(Instant.now().minus(Duration.ofHours(1))), key);
        // ...so a retry legitimately takes the key over and completes.
        String retry = idempotency.execute(key, req, String.class, () -> postOne("retry-" + UUID.randomUUID()));
        release.countDown();

        assertThatThrownBy(() -> slow.get(30, TimeUnit.SECONDS)).hasCauseInstanceOf(IdempotencyExceptions.ReservationLostException.class);
        assertThat(ledger.balance(b)).isEqualByComparingTo("1");                         // money moved exactly once
        assertThat(journals.findByIdempotencyKey(retry)).isPresent();
        assertThat(idempotency.execute(key, req, String.class, () -> "never")).isEqualTo(retry);
    }

    @Test
    void failureInjection_inDoubtCommitKeepsTheKeySoTheRetryReplaysInsteadOfRepeating() {
        Map<String, Object> req = Map.of("transfer", "in-doubt");
        String key = "idem-" + UUID.randomUUID();
        // The commit lands, then the caller still sees an exception (e.g. connection dropped while acknowledging).
        assertThatThrownBy(() -> idempotency.execute(key, req, String.class, () -> {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override public void afterCommit() { throw new IllegalStateException("network error after COMMIT"); }
            });
            return postOne("doubt-" + UUID.randomUUID());
        })).hasMessageContaining("after COMMIT");

        assertThat(keys.findById(key)).get().extracting(IdempotencyRecord::getStatus).isEqualTo(IdempotencyRecord.Status.COMPLETED);
        idempotency.execute(key, req, String.class, () -> postOne("doubt-retry-" + UUID.randomUUID()));
        assertThat(ledger.balance(b)).isEqualByComparingTo("1");                         // the retry replayed, not repeated
    }

    private static void await(CountDownLatch latch) {
        try {
            if (!latch.await(30, TimeUnit.SECONDS)) throw new IllegalStateException("timed out");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(e);
        }
    }
}
