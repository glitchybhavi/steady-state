package core;

/**
 * CLASS: RunEvent
 * SYLLABUS TOPIC: Unit 1 - Immutable Event Object & toString()
 * WHAT IS THIS CLASS?: Thread-safe immutable record of one execution event.
 */
public final class RunEvent {
    public enum Type {
        RUN_STARTED,
        STEP_STARTED,
        STEP_SUCCEEDED,
        STEP_RETRY_SCHEDULED,
        STEP_FAILED,
        STEP_SKIPPED,
        RUN_FINISHED
    }

    private final long timeMillis;
    private final Type type;
    private final String stepId;
    private final String message;

    public RunEvent(Type type, String stepId, String message) {
        this.timeMillis = System.currentTimeMillis();
        this.type = type;
        this.stepId = stepId;
        this.message = message;
    }

    public long getTimeMillis() {
        return timeMillis;
    }

    public Type getType() {
        return type;
    }

    public String getStepId() {
        return stepId;
    }

    public String getMessage() {
        return message;
    }

    @Override
    public String toString() {
        return type + " [" + stepId + "] " + message;
    }
}
