package engine;

import core.DependencyGraph;
import core.JobRun;
import core.StepRun;
import core.StepStatus;
import steps.FailurePolicy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * CLASS: RunState
 * SYLLABUS TOPIC: Unit 3 Synchronized Monitor Lock & Guarded wait/notifyAll
 * WHAT IS THIS CLASS?: Single-lock state coordinator for a running JobRun.
 * DEADLOCK-FREE RULE: RunState never calls ReadyQueue or RunListener while
 * holding its lock; it updates state and returns plain Lists for JobEngine.
 */
public class RunState {
    private final JobRun run;
    private final DependencyGraph graph;
    private final Map<String, Integer> unmetCount = new HashMap<>();

    public RunState(JobRun run, DependencyGraph graph) {
        this.run = run;
        this.graph = graph;
        for (String id : graph.allSteps()) {
            unmetCount.put(id, graph.dependenciesOf(id).size());
        }
    }

    public synchronized List<String> initialReadySteps() {
        List<String> ready = new ArrayList<>();
        for (String id : graph.allSteps()) {
            if (unmetCount.get(id) == 0) {
                ready.add(id);
            }
        }
        return ready;
    }

    public synchronized boolean tryMarkRunning(String id) {
        StepRun stepRun = run.getStepRun(id);
        if (stepRun.getStatus() != StepStatus.PENDING) {
            return false;
        }
        stepRun.markStarted();
        return true;
    }

    public synchronized void recordRetryAttempt(String id, String error) {
        run.getStepRun(id).recordRetryAttempt(error);
    }

    public synchronized List<String> markSucceeded(String id) {
        run.getStepRun(id).markSucceeded();
        List<String> nowReady = new ArrayList<>();
        for (String dependent : graph.dependentsOf(id)) {
            int left = unmetCount.get(dependent) - 1;
            unmetCount.put(dependent, left);
            if (left == 0 && run.getStepRun(dependent).getStatus() == StepStatus.PENDING) {
                nowReady.add(dependent);
            }
        }
        if (isFinished()) {
            notifyAll();
        }
        return nowReady;
    }

    public synchronized List<String> markFailed(String id, String error, FailurePolicy policy) {
        run.getStepRun(id).markFailed(error);
        List<String> skipped = new ArrayList<>();
        for (String other : policy.chooseStepsToSkip(id, graph)) {
            StepRun stepRun = run.getStepRun(other);
            if (stepRun.getStatus() == StepStatus.PENDING) {
                stepRun.markSkipped();
                skipped.add(other);
            }
        }
        if (isFinished()) {
            notifyAll();
        }
        return skipped;
    }

    public synchronized void awaitFinished() throws InterruptedException {
        while (!isFinished()) {
            wait();
        }
    }

    public synchronized JobRun.Status computeFinalStatus() {
        int succeeded = 0;
        for (StepRun stepRun : run.getStepRuns()) {
            if (stepRun.getStatus() == StepStatus.SUCCEEDED) {
                succeeded++;
            }
        }
        if (succeeded == graph.size()) {
            return JobRun.Status.SUCCEEDED;
        }
        if (succeeded == 0) {
            return JobRun.Status.FAILED;
        }
        return JobRun.Status.PARTIALLY_FAILED;
    }

    private boolean isFinished() {
        for (StepRun stepRun : run.getStepRuns()) {
            if (!stepRun.getStatus().isTerminal()) {
                return false;
            }
        }
        return true;
    }
}
