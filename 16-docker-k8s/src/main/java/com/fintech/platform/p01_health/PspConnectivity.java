package com.fintech.platform.p01_health;

import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

/** Stand-in for a critical downstream (PSP / database). Tests flip it to inject failure. */
@Component
public class PspConnectivity {
    private final AtomicBoolean up = new AtomicBoolean(true);
    public boolean isUp() { return up.get(); }
    public void set(boolean value) { up.set(value); }
}
