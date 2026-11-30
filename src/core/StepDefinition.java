package core;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * CLASS: StepDefinition
 * SYLLABUS TOPIC: Unit 1 & 2 - Encapsulation, Validation & Defensive Copy
 * WHAT IS THIS CLASS?: Immutable blueprint for one step: id, task, dependencies,
 * retry budget, and timeout limit.
 */
public class StepDefinition {
    private final String id;
    private final Step task;
    private final List<String> dependsOn;
    private final int maxRetries;
    private final int timeoutSeconds;

    public StepDefinition(String id, Step task, List<String> dependsOn,
            int maxRetries, int timeoutSeconds) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("step id is empty");
        }
        if (task == null) {
            throw new IllegalArgumentException("task is null");
        }
        if (maxRetries < 0) {
            throw new IllegalArgumentException("maxRetries cannot be negative");
        }
        if (timeoutSeconds <= 0) {
            throw new IllegalArgumentException("timeout must be positive");
        }

        this.id = id.trim();
        this.task = task;
        this.dependsOn = copyUniqueDependencies(dependsOn);
        this.maxRetries = maxRetries;
        this.timeoutSeconds = timeoutSeconds;
    }

    private List<String> copyUniqueDependencies(List<String> input) {
        if (input == null || input.isEmpty()) {
            return new ArrayList<>();
        }
        Set<String> unique = new LinkedHashSet<>();
        for (String dep : input) {
            if (dep != null && !dep.trim().isEmpty()) {
                unique.add(dep.trim());
            }
        }
        return new ArrayList<>(unique);
    }

    public String getId() {
        return id;
    }

    public Step getTask() {
        return task;
    }

    public List<String> getDependsOn() {
        return new ArrayList<>(dependsOn);
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public int getTimeoutSeconds() {
        return timeoutSeconds;
    }
}
