package com.fintech.internals.p01_lifecycle;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

/** Shared recorder for lifecycle callbacks. Static on purpose: beans and tests live in different contexts. */
public final class LifecycleLog {
    public static final List<String> EVENTS = new CopyOnWriteArrayList<>();

    private LifecycleLog() {}

    public static void record(String event) {
        EVENTS.add(event);
    }

    public static void reset() {
        EVENTS.clear();
    }
}
