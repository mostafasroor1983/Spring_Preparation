package com.fintech.concurrency.p01_safety;

import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/** Four counters; only the first is broken. */
public final class Counters {
    private Counters() {}

    public interface Counter { void increment(); long get(); }

    /** count++ is read-modify-write (three steps): concurrent increments are lost. */
    public static class Unsafe implements Counter {
        private long count;
        public void increment() { count++; }
        public long get() { return count; }
    }

    /** Correct; one monitor, contended under load. */
    public static class Synchronized implements Counter {
        private long count;
        public synchronized void increment() { count++; }
        public synchronized long get() { return count; }
    }

    /** Lock-free CAS on one cell: good for moderate contention, and when you need an exact read-and-act. */
    public static class Atomic implements Counter {
        private final AtomicLong count = new AtomicLong();
        public void increment() { count.incrementAndGet(); }
        public long get() { return count.get(); }
    }

    /** Striped cells summed on read: best for high-contention metrics; sum() is not an atomic snapshot. */
    public static class Adder implements Counter {
        private final LongAdder count = new LongAdder();
        public void increment() { count.increment(); }
        public long get() { return count.sum(); }
    }
}
