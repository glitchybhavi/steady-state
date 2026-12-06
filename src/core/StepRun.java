package core;

/**
 * CLASS: StepRun
 * SYLLABUS TOPIC: Unit 1, 3 & 4 - Synchronized State Machine & DB Rehydration
 * WHAT IS THIS CLASS?: Execution record of one step inside a JobRun. Runtime transitions
 * stay strictly one-way via StepStatus.canMoveTo(); crash recovery uses the startup-only
 * resetCrashedToPending() method after loading rows from persistence via fromDatabase().
 */
public class StepRun {
    private final String stepId;
    private StepStatus status = StepStatus.PENDING;
    private int attempts = 0;
    private long startedAt = 0L;
    private long endedAt = 0L;
    private String lastError = null;

    public StepRun(String stepId) {
        this.stepId = stepId;
    }

    private StepRun(String stepId, StepStatus status, int attempts,
            long startedAt, long endedAt, String lastError) {
        this.stepId = stepId;
        this.status = status;
        this.attempts = attempts;
        this.startedAt = startedAt;
        this.endedAt = endedAt;
        this.lastError = lastError;
    }

    public static StepRun fromDatabase(String stepId, StepStatus status, int attempts,
            long startedAt, long endedAt, String lastError) {
        return new StepRun(stepId, status, attempts, startedAt, endedAt, lastError);
    }

    public synchronized void resetCrashedToPending() {
        if (status == StepStatus.RUNNING) {
            status = StepStatus.PENDING;
        }
    }

    private void moveTo(StepStatus next) {
        if (!status.canMoveTo(next)) {
            throw new IllegalArgumentException(
                    stepId + ": " + status + " -> " + next + " is not allowed");
        }
        status = next;
    }

    public synchronized void markStarted() {
        moveTo(StepStatus.RUNNING);
        attempts = 1;
        startedAt = System.currentTimeMillis();
    }

    public synchronized void recordRetryAttempt(String error) {
        lastError = error;
        attempts++;
    }

    public synchronized void markSucceeded() {
        moveTo(StepStatus.SUCCEEDED);
        endedAt = System.currentTimeMillis();
    }

    public synchronized void markFailed(String error) {
        moveTo(StepStatus.FAILED);
        lastError = error;
        endedAt = System.currentTimeMillis();
    }

    public synchronized void markSkipped() {
        moveTo(StepStatus.SKIPPED);
        endedAt = System.currentTimeMillis();
    }

    public String getStepId() {
        return stepId;
    }

    public synchronized StepStatus getStatus() {
        return status;
    }

    public synchronized int getAttempts() {
        return attempts;
    }

    public synchronized long getStartedAt() {
        return startedAt;
    }

    public synchronized long getEndedAt() {
        return endedAt;
    }

    public synchronized String getLastError() {
        return lastError;
    }

    @Override
    public synchronized String toString() {
        return stepId + " [" + status + ", attempts=" + attempts + "]";
    }
}
