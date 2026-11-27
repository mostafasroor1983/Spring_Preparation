package com.fintech.concurrency.p04_vthreads;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * The repo is pinned to {@code --release 17}, where the virtual-thread API does not exist at compile time.
 * This helper reaches {@code Executors.newVirtualThreadPerTaskExecutor()} reflectively when the RUNTIME is
 * Java 21+, and falls back to a bounded platform pool otherwise. On a Java 21 codebase you would simply write
 * {@code Executors.newVirtualThreadPerTaskExecutor()} or set {@code spring.threads.virtual.enabled=true}.
 */
public final class VirtualThreads {
    private VirtualThreads() {}

    public static boolean available() {
        return Runtime.version().feature() >= 21;
    }

    public static ExecutorService perTaskExecutorOrFallback(int fallbackThreads) {
        if (available()) {
            try {
                return (ExecutorService) MethodHandles.publicLookup()
                        .findStatic(Executors.class, "newVirtualThreadPerTaskExecutor", MethodType.methodType(ExecutorService.class))
                        .invoke();
            } catch (Throwable e) {
                throw new IllegalStateException("virtual threads expected on Java " + Runtime.version(), e);
            }
        }
        return Executors.newFixedThreadPool(fallbackThreads);
    }

    public static boolean isVirtual(Thread t) {
        try {
            return (boolean) Thread.class.getMethod("isVirtual").invoke(t);
        } catch (ReflectiveOperationException e) {
            return false;   // Java 17: no such method, no virtual threads
        }
    }
}
