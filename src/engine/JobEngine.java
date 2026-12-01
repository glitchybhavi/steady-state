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
import steps.FailurePolicy;
import steps.RetryPolicy;
import steps.SchedulingStrategy;
import java.util.ArrayList;
import java.util.List;

/**
 * CLASS: JobEngine
 * SYLLABUS TOPIC: Unit 3 Multithreading (Thread, Runnable, join, interrupt,
 * daemon threads, volatile, synchronized, wait/notifyAll)
 * WHAT IS THIS CLASS?: Validates and executes a Job DAG across worker threads
 * with per-attempt join(timeout) deadlines, in-worker retry backoff, and
 * graph-aware failure propagation.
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

    public JobRun execute(Job job) throws InvalidJobException, InterruptedException {
        DependencyGraph graph = DependencyGraph.from(job);
        JobRun run = new JobRun(JobRun.nextRunId(), job);
        RunState state = new RunState(run, graph);
        ReadyQueue queue = new ReadyQueue(schedulingStrategy);

        run.markStarted();
        fire(RunEvent.Type.RUN_STARTED, "-",
                run.getRunId() + " started, policy: " + failurePolicy.getName());

        Thread[] workers = new Thread[workerCount];
        for (int i = 0; i < workerCount; i++) {
            workers[i] = new Thread(new StepWorker(job, state, queue), "worker-" + (i + 1));
            workers[i].start();
        }

        try {
            for (String id : state.initialReadySteps()) {
                queue.put(job.getStep(id));
            }
            state.awaitFinished();
        } catch (InterruptedException e) {
            for (Thread worker : workers) {
                worker.interrupt();
            }
            throw e;
        } finally {
            queue.close();
            boolean joinInterrupted = false;
            for (Thread worker : workers) {
                while (worker.isAlive()) {
                    try {
                        worker.join();
                    } catch (InterruptedException e) {
                        joinInterrupted = true;
                        worker.interrupt();
                    }
                }
            }
            if (joinInterrupted) {
                Thread.currentThread().interrupt();
            }
        }

        run.finish(state.computeFinalStatus());
        dao.save(run);
        fire(RunEvent.Type.RUN_FINISHED, "-",
                run.getRunId() + " ended as " + run.getStatus());
        return run;
    }

    private void fire(RunEvent.Type type, String stepId, String message) {
        RunEvent event = new RunEvent(type, stepId, message);
        List<RunListener> snapshot;
        synchronized (this) {
            snapshot = new ArrayList<>(listeners);
        }
        for (RunListener listener : snapshot) {
            listener.onEvent(event);
        }
    }

    private String runAttemptWithTimeout(StepDefinition def, int attempt) throws Exception {
        AttemptRunner runner = new AttemptRunner(def.getTask());
        Thread attemptThread = new Thread(runner, def.getId() + "-attempt-" + attempt);
        attemptThread.setDaemon(true);
        attemptThread.start();

        long timeoutMillis = def.getTimeoutSeconds() * 1000L;
        try {
            attemptThread.join(timeoutMillis);
        } catch (InterruptedException e) {
            attemptThread.interrupt();
            throw e;
        }

        if (attemptThread.isAlive()) {
            attemptThread.interrupt();
            throw new StepTimeoutException(
                    def.getId() + " timed out after " + def.getTimeoutSeconds() + "s");
        }

        Throwable failure = runner.getFailure();
        if (failure != null) {
            if (failure instanceof InterruptedException) {
                String msg = (failure.getMessage() != null)
                        ? failure.getMessage()
                        : "step interrupted";
                throw new Exception(msg, failure);
            }
            if (failure instanceof Exception) {
                throw (Exception) failure;
            }
            throw new Exception(failure.toString(), failure);
        }

        String output = runner.getOutput();
        return (output != null) ? output : (def.getId() + " completed");
    }

    private class StepWorker implements Runnable {
        private final Job job;
        private final RunState state;
        private final ReadyQueue queue;

        StepWorker(Job job, RunState state, ReadyQueue queue) {
            this.job = job;
            this.state = state;
            this.queue = queue;
        }

        @Override
        public void run() {
            try {
                StepDefinition def;
                while ((def = queue.take()) != null) {
                    if (!state.tryMarkRunning(def.getId())) {
                        continue;
                    }
                    executeStep(def);
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }

        private void executeStep(StepDefinition def) throws InterruptedException {
            String id = def.getId();
            int attempt = 1;
            while (true) {
                fire(RunEvent.Type.STEP_STARTED, id,
                        "attempt " + attempt + " on " + Thread.currentThread().getName());
                try {
                    String output = runAttemptWithTimeout(def, attempt);
                    List<String> nowReady = state.markSucceeded(id);
                    fire(RunEvent.Type.STEP_SUCCEEDED, id, output);
                    for (String nextId : nowReady) {
                        queue.put(job.getStep(nextId));
                    }
                    return;
                } catch (InterruptedException e) {
                    throw e;
                } catch (Exception e) {
                    String reason = (e.getMessage() != null && !e.getMessage().isEmpty())
                            ? e.getMessage()
                            : e.getClass().getSimpleName();
                    if (retryPolicy.shouldRetry(attempt, def.getMaxRetries())) {
                        long delay = retryPolicy.delayMillis(attempt);
                        fire(RunEvent.Type.STEP_RETRY_SCHEDULED, id,
                                "attempt " + attempt + " failed (" + reason
                                        + "), retry in " + delay + " ms");
                        if (delay > 0L) {
                            Thread.sleep(delay);
                        }
                        state.recordRetryAttempt(id, reason);
                        attempt++;
                    } else {
                        List<String> skipped = state.markFailed(id, reason, failurePolicy);
                        fire(RunEvent.Type.STEP_FAILED, id,
                                reason + " after " + attempt + " attempt(s)");
                        for (String skippedId : skipped) {
                            fire(RunEvent.Type.STEP_SKIPPED, skippedId,
                                    "skipped because " + id + " failed");
                        }
                        return;
                    }
                }
            }
        }
    }

    private static class AttemptRunner implements Runnable {
        private final Step step;
        private volatile String output;
        private volatile Throwable failure;

        AttemptRunner(Step step) {
            this.step = step;
        }

        @Override
        public void run() {
            try {
                output = step.execute();
            } catch (Throwable t) {
                failure = t;
            }
        }

        String getOutput() {
            return output;
        }

        Throwable getFailure() {
            return failure;
        }
    }
}
