package com.fintech.integrity.p07_twopc;

import java.util.ArrayList;
import java.util.List;

/**
 * Orchestrated saga: each local transaction commits immediately; on failure, previously completed steps are
 * compensated in reverse order. No locks are held across steps; intermediate states are visible (eventual
 * consistency) and compensations must be idempotent and may themselves need retries.
 */
public class SagaOrchestrator {

    public record Step(String name, Runnable action, Runnable compensation) {}
    public record Result(boolean success, List<String> executed, List<String> compensated, String failedStep) {}

    public Result run(List<Step> steps) {
        List<String> executed = new ArrayList<>();
        for (Step step : steps) {
            try {
                step.action().run();
                executed.add(step.name());
            } catch (RuntimeException failure) {
                List<String> compensated = new ArrayList<>();
                for (int i = executed.size() - 1; i >= 0; i--) {
                    steps.get(i).compensation().run();
                    compensated.add(steps.get(i).name());
                }
                return new Result(false, List.copyOf(executed), compensated, step.name());
            }
        }
        return new Result(true, List.copyOf(executed), List.of(), null);
    }
}
