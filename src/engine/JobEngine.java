package engine;

import core.DependencyGraph;
import core.Job;
import core.JobRun;
import core.RunDAO;
import core.RunEvent;
import core.RunListener;
import core.SteadyStateException.InvalidJobException;
import core.SteadyStateException.StepTimeoutException;
import core.Step;
import core.StepDefinition;
import core.StepRun;
import core.StepStatus;
import steps.FailurePolicy;
import steps.RetryPolicy;
import steps.SchedulingStrategy;
import java.util.ArrayList;
import java.util.List;

/**
 * CLASS: JobEngine
 * SYLLABUS TOPIC: Unit 3 - Multithreading, Crash Recovery & Lock-Free Checkpoints
 * WHAT IS THIS CLASS?: Validates and executes (or resumes) a Job DAG across worker
 * threads with per-attempt join(timeout) deadlines, in-worker retry backoff,
 * graph-aware failure propagation, and incremental persistence outside RunState locks.
 */
public class JobEngine {
    private final int workerCount;
    private final RetryPolicy retryPolicy;
    private final FailurePolicy failurePolicy;
    private final SchedulingStrategy schedulingStrategy;
    private final RunDAO dao;
    private final List<RunListener> listeners = new ArrayList<>();

    public JobEngine(int workerCount, RetryPolicy retryPolicy,
            FailurePolicy failurePolicy, SchedulingStrategy schedulingStrategy,
            RunDAO dao) {
        if (workerCount <= 0) {
            throw new IllegalArgumentException("workerCount must be positive");
        }
        this.workerCount = workerCount;
        this.retryPolicy = retryPolicy;
        this.failurePolicy = failurePolicy;
        this.schedulingStrategy = schedulingStrategy;
        this.dao = dao;
    }

    public synchronized void addListener(RunListener listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    private void emit(RunEvent.Type type, String stepId, String message) {
        List<RunListener> snapshot;
        synchronized (this) {
            snapshot = new ArrayList<>(listeners);
        }
        RunEvent event = new RunEvent(type, stepId, message);
        for (RunListener listener : snapshot) {
            listener.onEvent(event);
        }
    }

    public JobRun execute(Job job) throws InvalidJobException, InterruptedException {
        DependencyGraph graph = DependencyGraph.from(job);
        JobRun run = new JobRun(JobRun.nextRunId(), job);
        return executeRun(job, run, graph);
    }

    public JobRun resume(JobRun crashedRun, Job job)
            throws InvalidJobException, InterruptedException {
        if (crashedRun == null) {
            throw new InvalidJobException("crashedRun cannot be null");
        }
        DependencyGraph graph = DependencyGraph.from(job);

        for (String stepId : graph.allSteps()) {
            if (crashedRun.getStepRun(stepId) == null) {
                throw new InvalidJobException(
                        "Cannot resume " + crashedRun.getRunId()
                                + ": missing step '" + stepId + "' in job blueprint");
            }
        }

        for (StepRun stepRun : crashedRun.getStepRuns()) {
            stepRun.resetCrashedToPending();
        }
        for (StepRun stepRun : crashedRun.getStepRuns()) {
            if (stepRun.getStatus() == StepStatus.FAILED) {
                for (String toSkip : failurePolicy.chooseStepsToSkip(
                        stepRun.getStepId(), graph)) {
                    StepRun dependent = crashedRun.getStepRun(toSkip);
                    if (dependent != null
                            && dependent.getStatus() == StepStatus.PENDING) {
                        dependent.markSkipped();
                    }
                }
            }
        }
        return executeRun(job, crashedRun, graph);
    }

    private JobRun executeRun(Job job, JobRun run, DependencyGraph graph)
            throws InterruptedException {
        run.markStarted();
        dao.save(run);

        emit(RunEvent.Type.RUN_STARTED, "-",
                "Starting " + run.getJobName() + " (" + run.getRunId() + ")");

        RunState state = new RunState(run, graph);
        ReadyQueue readyQueue = new ReadyQueue(schedulingStrategy);

        Thread[] workers = new Thread[workerCount];
        for (int i = 0; i < workerCount; i++) {
            workers[i] = new Thread(
                    new StepWorker(job, run, state, readyQueue),
                    "Worker-" + (i + 1));
            workers[i].start();
        }

        try {
            for (String id : state.initialReadySteps()) {
                readyQueue.put(job.getStep(id));
            }
            state.awaitFinished();
        } finally {
            readyQueue.close();
            for (int i = 0; i < workers.length; i++) {
                if (workers[i] != null) {
                    try {
                        workers[i].join(2000L);
                        if (workers[i].isAlive()) {
                            workers[i].interrupt();
                        }
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                    }
                }
            }
        }

        JobRun.Status finalStatus = computeFinalStatus(run);
        run.finish(finalStatus);
        dao.save(run);
        emit(RunEvent.Type.RUN_FINISHED, "-",
                "Finished " + run.getRunId() + " with status " + finalStatus);
        return run;
    }

    private JobRun.Status computeFinalStatus(JobRun run) {
        int succeeded = 0;
        int failedOrSkipped = 0;
        for (StepRun sr : run.getStepRuns()) {
            if (sr.getStatus() == StepStatus.SUCCEEDED) {
                succeeded++;
            } else {
                failedOrSkipped++;
            }
        }
        if (failedOrSkipped == 0) {
            return JobRun.Status.SUCCEEDED;
        }
        if (succeeded > 0) {
            return JobRun.Status.PARTIALLY_FAILED;
        }
        return JobRun.Status.FAILED;
    }

    private String executeSingleAttempt(StepDefinition def, int attempt) throws Exception {
        AttemptRunner runner = new AttemptRunner(def.getTask());
        Thread attemptThread = new Thread(runner, def.getId() + "-attempt-" + attempt);
        attemptThread.setDaemon(true);
        attemptThread.start();

        try {
            attemptThread.join(def.getTimeoutSeconds() * 1000L);
        } catch (InterruptedException e) {
            attemptThread.interrupt();
            throw e;
        }

        if (attemptThread.isAlive()) {
            attemptThread.interrupt();
            attemptThread.join(500L);
            throw new StepTimeoutException(
                    "timed out after " + def.getTimeoutSeconds() + "s");
        }
        if (runner.error != null) {
            throw runner.error;
        }
        return runner.output;
    }

    /**
     * Consumer worker thread pulling ready steps from ReadyQueue.
     */
    private class StepWorker implements Runnable {
        private final Job job;
        private final JobRun run;
        private final RunState state;
        private final ReadyQueue readyQueue;

        StepWorker(Job job, JobRun run, RunState state, ReadyQueue readyQueue) {
            this.job = job;
            this.run = run;
            this.state = state;
            this.readyQueue = readyQueue;
        }

        @Override
        public void run() {
            try {
                while (true) {
                    StepDefinition def = readyQueue.take();
                    if (def == null) {
                        break;
                    }
                    runStepWithRetries(def);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void runStepWithRetries(StepDefinition def) {
            if (!state.tryMarkRunning(def.getId())) {
                return;
            }
            dao.save(run);
            emit(RunEvent.Type.STEP_STARTED, def.getId(),
                    "started on " + Thread.currentThread().getName());

            int attempt = 1;
            String lastError = "unknown failure";
            boolean settled = false;

            try {
                while (true) {
                    try {
                        String output = executeSingleAttempt(def, attempt);
                        List<String> unlocked = state.markSucceeded(def.getId());
                        settled = true;
                        dao.save(run);
                        emit(RunEvent.Type.STEP_SUCCEEDED, def.getId(), output);
                        for (String nextId : unlocked) {
                            readyQueue.put(job.getStep(nextId));
                        }
                        return;
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        lastError = "interrupted while running";
                        break;
                    } catch (Exception e) {
                        lastError = (e.getMessage() != null)
                                ? e.getMessage() : e.getClass().getSimpleName();
                    }

                    if (!retryPolicy.shouldRetry(attempt, def.getMaxRetries())) {
                        break;
                    }
                    long delay = retryPolicy.delayMillis(attempt);
                    state.recordRetryAttempt(def.getId(), lastError);
                    emit(RunEvent.Type.STEP_RETRY_SCHEDULED, def.getId(),
                            "retry " + attempt + " in " + delay + " ms (" + lastError + ")");
                    try {
                        Thread.sleep(delay);
                    } catch (InterruptedException ie) {
                        Thread.currentThread().interrupt();
                        lastError = "interrupted during retry backoff";
                        break;
                    }
                    attempt++;
                }

                List<String> skipped = state.markFailedAndSkip(
                        def.getId(), lastError, failurePolicy);
                settled = true;
                dao.save(run);
                emit(RunEvent.Type.STEP_FAILED, def.getId(), lastError);
                for (String skippedId : skipped) {
                    emit(RunEvent.Type.STEP_SKIPPED, skippedId,
                            "skipped because " + def.getId() + " failed");
                }
            } finally {
                if (!settled) {
                    List<String> skipped = state.markFailedAndSkip(
                            def.getId(), "unexpected error", failurePolicy);
                    dao.save(run);
                    emit(RunEvent.Type.STEP_FAILED, def.getId(), "unexpected error");
                    for (String skippedId : skipped) {
                        emit(RunEvent.Type.STEP_SKIPPED, skippedId,
                                "skipped because " + def.getId() + " failed");
                    }
                }
            }
        }
    }

    /**
     * Runs a single step attempt inside its own dedicated daemon thread.
     */
    private static class AttemptRunner implements Runnable {
        private final Step task;
        private volatile String output = null;
        private volatile Exception error = null;

        AttemptRunner(Step task) {
            this.task = task;
        }

        @Override
        public void run() {
            try {
                output = task.execute();
            } catch (Exception e) {
                error = e;
            }
        }
    }
}
