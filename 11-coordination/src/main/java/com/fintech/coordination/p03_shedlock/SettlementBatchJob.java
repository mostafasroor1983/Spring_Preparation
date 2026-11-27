package com.fintech.coordination.p03_shedlock;

import net.javacrumbs.shedlock.spring.annotation.SchedulerLock;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * The scheduled job. With N instances each running the scheduler, only the one that wins the ShedLock row
 * executes; the others skip silently. lockAtLeastFor protects against clock drift making a second instance run
 * right after the first finished.
 */
@Component
public class SettlementBatchJob {

    private final AtomicInteger runs = new AtomicInteger();

    // In production: @Scheduled(cron = "0 0 2 * * *") on this method; tests invoke it via LockingTaskExecutor instead.
    @SchedulerLock(name = "settlement-batch", lockAtMostFor = "PT10M", lockAtLeastFor = "PT1S")
    public void run() {
        runs.incrementAndGet();
        try { Thread.sleep(200); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
    }

    public int runs() { return runs.get(); }
}
