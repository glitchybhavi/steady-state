package core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CLASS: JobRun
 * SYLLABUS TOPIC: Unit 1, 2, 3 & 4 - Composition, LinkedHashMap, Synchronization & DB Rehydration
 * WHAT IS THIS CLASS?: Master execution record holding runId, jobName/job reference,
 * overall status, timestamps, and every StepRun in declaration order.
 */
public class JobRun {
    public enum Status {
        CREATED,
        RUNNING,
        SUCCEEDED,
        PARTIALLY_FAILED,
        FAILED
    }

    private static int runCounter = 0;

    private final String runId;
    private final Job job;
    private final String jobName;
    private Status status = Status.CREATED;
    private final Map<String, StepRun> stepRuns = new LinkedHashMap<>();
    private long startedAt = 0L;
    private long endedAt = 0L;

    public JobRun(String runId, Job job) {
        this.runId = runId;
        this.job = job;
        this.jobName = job.getName();
        for (StepDefinition def : job.getSteps()) {
            stepRuns.put(def.getId(), new StepRun(def.getId()));
        }
    }

    private JobRun(String runId, String jobName, Status status,
            long startedAt, long endedAt, List<StepRun> loadedSteps) {
        this.runId = runId;
        this.job = null;
        this.jobName = jobName;
        this.status = status;
        this.startedAt = startedAt;
        this.endedAt = endedAt;
        if (loadedSteps != null) {
            for (StepRun stepRun : loadedSteps) {
                stepRuns.put(stepRun.getStepId(), stepRun);
            }
        }
    }

    public static JobRun fromDatabase(String runId, String jobName, Status status,
            long startedAt, long endedAt, List<StepRun> loadedSteps) {
        return new JobRun(runId, jobName, status, startedAt, endedAt, loadedSteps);
    }

    public static synchronized String nextRunId() {
        runCounter++;
        return "RUN-" + runCounter;
    }

    public static synchronized void syncCounter(int maxExistingNumber) {
        if (maxExistingNumber > runCounter) {
            runCounter = maxExistingNumber;
        }
    }

    public synchronized void markStarted() {
        status = Status.RUNNING;
        if (startedAt == 0L) {
            startedAt = System.currentTimeMillis();
        }
    }

    public synchronized void finish(Status finalStatus) {
        status = finalStatus;
        endedAt = System.currentTimeMillis();
    }

    public StepRun getStepRun(String id) {
        return stepRuns.get(id);
    }

    public List<StepRun> getStepRuns() {
        return new ArrayList<>(stepRuns.values());
    }

    public String getRunId() {
        return runId;
    }

    public Job getJob() {
        return job;
    }

    public String getJobName() {
        return (job != null) ? job.getName() : jobName;
    }

    public synchronized Status getStatus() {
        return status;
    }

    public synchronized long getStartedAt() {
        return startedAt;
    }

    public synchronized long getEndedAt() {
        return endedAt;
    }

    @Override
    public synchronized String toString() {
        return runId + " | " + getJobName() + " | " + status;
    }
}
