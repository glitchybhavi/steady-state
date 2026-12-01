package steps;

import core.DependencyGraph;
import java.util.ArrayList;
import java.util.List;

/**
 * INTERFACE: FailurePolicy
 * SYLLABUS TOPIC: Unit 1 & 2 Graph-Aware Failure Strategy Interface
 * WHAT IS THIS CLASS?: Chooses which PENDING steps become SKIPPED when a step fails.
 */
public interface FailurePolicy {

    String getName();

    List<String> chooseStepsToSkip(String failedStepId, DependencyGraph graph);

    class SkipDependents implements FailurePolicy {
        @Override public String getName() { return "skip-dependents"; }

        @Override public List<String> chooseStepsToSkip(String failedStepId, DependencyGraph graph) {
            return new ArrayList<>(graph.transitiveDependentsOf(failedStepId));
        }
    }

    class FailFast implements FailurePolicy {
        @Override public String getName() { return "fail-fast"; }

        @Override public List<String> chooseStepsToSkip(String failedStepId, DependencyGraph graph) {
            List<String> everyone = new ArrayList<>(graph.allSteps());
            everyone.remove(failedStepId);
            return everyone;
        }
    }
}
