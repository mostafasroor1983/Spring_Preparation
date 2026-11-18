package com.fintech.microservices;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;

import java.util.ArrayList;
import java.util.List;

/**
 * Minimal consumer-driven contract format (the idea behind Pact and Spring Cloud Contract):
 * the consumer writes the contract; the provider build verifies it; the consumer build stubs from it.
 * The SAME file is used on both sides, so they cannot drift apart silently.
 */
public final class Contracts {
    private Contracts() {}

    public record Contract(String name, String method, String path, int status, String contentType, JsonNode body, JsonNode matchers) {}

    public static List<Contract> load(String dir) throws Exception {
        ObjectMapper om = new ObjectMapper();
        List<Contract> out = new ArrayList<>();
        for (Resource r : new PathMatchingResourcePatternResolver().getResources("classpath:contracts/" + dir + "/*.json")) {
            JsonNode n = om.readTree(r.getInputStream());
            out.add(new Contract(r.getFilename(), n.at("/request/method").asText(), n.at("/request/path").asText(),
                    n.at("/response/status").asInt(), n.at("/response/contentType").asText(), n.at("/response/body"), n.at("/response/matchers")));
        }
        return out;
    }
}
