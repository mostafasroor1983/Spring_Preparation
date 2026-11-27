package com.fintech.scaling.p04_tenancy;

/** Set by a web filter from the JWT / subdomain / header; cleared in finally. Never trust the request body for it. */
public final class TenantContext {
    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();
    private TenantContext() {}
    public static void set(String tenant) { CURRENT.set(tenant); }
    public static String get() { return CURRENT.get(); }
    public static void clear() { CURRENT.remove(); }
}
