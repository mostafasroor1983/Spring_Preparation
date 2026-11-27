package com.fintech.internals.p02_proxy;

import org.springframework.scheduling.annotation.Async;

import java.util.concurrent.CompletableFuture;

public class AsyncReporter {

    @Async
    public CompletableFuture<String> threadName() {
        return CompletableFuture.completedFuture(Thread.currentThread().getName());
    }

    /** Self-invocation: runs synchronously on the caller thread, no matter what @Async says. */
    public String selfInvokedThreadName() throws Exception {
        return threadName().get();
    }
}
