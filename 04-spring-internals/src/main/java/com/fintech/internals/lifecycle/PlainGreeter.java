package com.fintech.internals.lifecycle;

public class PlainGreeter implements Greeter {
    @Override
    public String greet(String name) {
        return "Hello " + name;
    }
}
