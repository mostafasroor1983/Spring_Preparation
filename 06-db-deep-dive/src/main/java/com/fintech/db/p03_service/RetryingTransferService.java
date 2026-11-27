package com.fintech.db.p03_service;

import org.springframework.dao.ConcurrencyFailureException;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.util.concurrent.ThreadLocalRandom;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Retry lives OUTSIDE the transactional bean: a retry loop inside the same @Transactional method would re-run
 * inside the already-doomed transaction. ConcurrencyFailureException covers optimistic failures, deadlocks and
 * serialization failures (SQLSTATE 40001/40P01), all of which are safe to retry when the operation is idempotent.
 */
@Service
public class RetryingTransferService {

    private final TransferService transfers;
    private final AtomicInteger retries = new AtomicInteger();

    public RetryingTransferService(TransferService transfers) {
        this.transfers = transfers;
    }

    public void transferWithRetry(Long fromId, Long toId, BigDecimal amount, int maxAttempts) {
        for (int attempt = 1; ; attempt++) {
            try {
                transfers.transferOptimistic(fromId, toId, amount);
                return;
            } catch (ConcurrencyFailureException e) {
                if (attempt >= maxAttempts) throw e;
                retries.incrementAndGet();
                sleepWithJitter(attempt);
            }
        }
    }

    public int retryCount() { return retries.get(); }

    private static void sleepWithJitter(int attempt) {
        try {
            Thread.sleep(Math.min(200, (1L << attempt) * 5) + ThreadLocalRandom.current().nextInt(10));
        } catch (InterruptedException ie) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException(ie);
        }
    }
}
