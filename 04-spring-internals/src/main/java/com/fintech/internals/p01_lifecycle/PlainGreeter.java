package com.fintech.internals.p01_lifecycle;

public class PlainGreeter implements Greeter {
    @Override
    public String greet(String name) {
        return "Hello " + name;
    }
}
