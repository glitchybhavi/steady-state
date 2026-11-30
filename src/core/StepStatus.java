package core;

/**
 * ENUM: StepStatus
 * SYLLABUS TOPIC: Unit 1 - Enum & Guarded State Transitions
 * WHAT IS THIS CLASS?: Strictly one-way lifecycle states for a single step run.
 */
public enum StepStatus {
    PENDING,
    RUNNING,
    SUCCEEDED,
    FAILED,
    SKIPPED;

    public boolean isTerminal() {
        return this == SUCCEEDED || this == FAILED || this == SKIPPED;
    }

    public boolean canMoveTo(StepStatus next) {
        switch (this) {
            case PENDING:
                return next == RUNNING || next == SKIPPED;
            case RUNNING:
                return next == SUCCEEDED || next == FAILED;
            default:
                return false;
        }
    }
}
