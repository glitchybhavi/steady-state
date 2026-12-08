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
 * SYLLABUS TOPIC: Unit 3 - Synchronized Monitor Lock & Guarded wait/notifyAll
 * WHAT IS THIS CLASS?: Single-lock state coordinator for a running or resumed JobRun.
 * DEADLOCK-FREE RULE: RunState never calls ReadyQueue, RunDAO, or RunListener while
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
            int unmet = 0;
            for (String dep : graph.dependenciesOf(id)) {
                StepRun depRun = run.getStepRun(dep);
                if (depRun == null || depRun.getStatus() != StepStatus.SUCCEEDED) {
                    unmet++;
                }
            }
            unmetCount.put(id, unmet);
        }
    }

    public synchronized List<String> initialReadySteps() {
        List<String> ready = new ArrayList<>();
        for (String id : graph.allSteps()) {
            StepRun sr = run.getStepRun(id);
            if (unmetCount.get(id) == 0 && sr != null
                    && sr.getStatus() == StepStatus.PENDING) {
                ready.add(id);
            }
        }
        return ready;
    }

    public synchronized boolean tryMarkRunning(String id) {
        StepRun stepRun = run.getStepRun(id);
        if (stepRun == null || stepRun.getStatus() != StepStatus.PENDING) {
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

        if (isAllTerminal()) {
            notifyAll();
        }
        return nowReady;
    }

    public synchronized List<String> markFailedAndSkip(
            String id, String error, FailurePolicy policy) {
        run.getStepRun(id).markFailed(error);

        List<String> skipped = new ArrayList<>();
        for (String target : policy.chooseStepsToSkip(id, graph)) {
            StepRun stepRun = run.getStepRun(target);
            if (stepRun != null && stepRun.getStatus() == StepStatus.PENDING) {
                stepRun.markSkipped();
                skipped.add(target);
            }
        }

        if (isAllTerminal()) {
            notifyAll();
        }
        return skipped;
    }

    public synchronized boolean isAllTerminal() {
        for (String id : graph.allSteps()) {
            StepRun stepRun = run.getStepRun(id);
            if (stepRun == null || !stepRun.getStatus().isTerminal()) {
                return false;
            }
        }
        return true;
    }

    public synchronized void awaitFinished() throws InterruptedException {
        while (!isAllTerminal()) {
            wait();
        }
    }
}
