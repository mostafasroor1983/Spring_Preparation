package com.fintech.internals.p01_lifecycle;

import java.util.concurrent.atomic.AtomicInteger;

/** Prototype-scoped candidate; each instance has its own id. */
public class Counter {
    private static final AtomicInteger SEQ = new AtomicInteger();
    private final int id = SEQ.incrementAndGet();

    public int id() { return id; }
}
