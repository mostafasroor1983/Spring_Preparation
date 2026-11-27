package com.fintech.internals.p02_proxy;

/** Classic self-invocation trap: outer() calls this.inner(), bypassing the proxy around inner(). */
public class PaymentOpsImpl implements PaymentOps {

    @Override
    @Counted
    public String outer() {
        return "outer->" + inner();
    }

    @Override
    @Counted
    public String inner() {
        return "inner";
    }

    @Counted
    public final String finalMethod() {
        return "final";
    }

    public String callsPrivate() {
        return privateCounted();
    }

    @Counted
    private String privateCounted() {
        return "private";
    }
}
