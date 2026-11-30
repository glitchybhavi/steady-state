package core;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CLASS: JobRun
 * SYLLABUS TOPIC: Unit 1, 2 & 3 - Composition, LinkedHashMap & Synchronized Static ID
 * WHAT IS THIS CLASS?: Master execution record holding runId, job, overall status,
 * timestamps, and every StepRun in declaration order.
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
    private Status status = Status.CREATED;
    private final Map<String, StepRun> stepRuns = new LinkedHashMap<>();
    private long startedAt = 0L;
    private long endedAt = 0L;

    public JobRun(String runId, Job job) {
        this.runId = runId;
        this.job = job;
        for (StepDefinition def : job.getSteps()) {
            stepRuns.put(def.getId(), new StepRun(def.getId()));
        }
    }

    public static synchronized String nextRunId() {
        runCounter++;
        return "RUN-" + runCounter;
    }

    public void markStarted() {
        status = Status.RUNNING;
        startedAt = System.currentTimeMillis();
    }

    public void finish(Status finalStatus) {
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

    public Status getStatus() {
        return status;
    }

    public long getStartedAt() {
        return startedAt;
    }

    public long getEndedAt() {
        return endedAt;
    }

    @Override
    public String toString() {
        return runId + " | " + job.getName() + " | " + status;
    }
}
