package core;

/**
 * CLASS: StepRun
 * SYLLABUS TOPIC: Unit 1 - Encapsulation, Guarded State Machine & toString()
 * WHAT IS THIS CLASS?: Live execution record of one step inside a JobRun.
 * NOTE FOR PHASE 2: Runtime transitions stay strictly one-way (no RUNNING -> PENDING).
 * Crash recovery (JobEngine.resume) will rehydrate persisted RUNNING rows back to
 * PENDING at startup before worker threads begin.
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

    private void moveTo(StepStatus next) {
        if (!status.canMoveTo(next)) {
            throw new IllegalArgumentException(
                    stepId + ": " + status + " -> " + next + " is not allowed");
        }
        status = next;
    }

    public void markStarted() {
        moveTo(StepStatus.RUNNING);
        attempts = 1;
        startedAt = System.currentTimeMillis();
    }

    public void recordRetryAttempt(String error) {
        lastError = error;
        attempts++;
    }

    public void markSucceeded() {
        moveTo(StepStatus.SUCCEEDED);
        endedAt = System.currentTimeMillis();
    }

    public void markFailed(String error) {
        moveTo(StepStatus.FAILED);
        lastError = error;
        endedAt = System.currentTimeMillis();
    }

    public void markSkipped() {
        moveTo(StepStatus.SKIPPED);
        endedAt = System.currentTimeMillis();
    }

    public String getStepId() {
        return stepId;
    }

    public StepStatus getStatus() {
        return status;
    }

    public int getAttempts() {
        return attempts;
    }

    public long getStartedAt() {
        return startedAt;
    }

    public long getEndedAt() {
        return endedAt;
    }

    public String getLastError() {
        return lastError;
    }

    @Override
    public String toString() {
        return stepId + " [" + status + ", attempts=" + attempts + "]";
    }
}
