package core;

import core.SteadyStateException.InvalidJobException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CLASS: Job
 * SYLLABUS TOPIC: Unit 1 & 2 - Composition & LinkedHashMap
 * WHAT IS THIS CLASS?: Named collection of StepDefinitions preserving insertion order.
 */
public class Job {
    private final String name;
    private final Map<String, StepDefinition> steps = new LinkedHashMap<>();

    public Job(String name) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("job name is empty");
        }
        this.name = name.trim();
    }

    public void addStep(StepDefinition step) throws InvalidJobException {
        if (step == null) {
            throw new InvalidJobException("step cannot be null");
        }
        if (steps.containsKey(step.getId())) {
            throw new InvalidJobException("duplicate step id: " + step.getId());
        }
        steps.put(step.getId(), step);
    }

    public StepDefinition getStep(String id) {
        return steps.get(id);
    }

    public List<StepDefinition> getSteps() {
        return new ArrayList<>(steps.values());
    }

    public int size() {
        return steps.size();
    }

    public String getName() {
        return name;
    }
}
