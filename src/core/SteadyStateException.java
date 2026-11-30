package core;

/**
 * CLASS: SteadyStateException
 * SYLLABUS TOPIC: Unit 1 - Custom Checked Exception Hierarchy
 * WHAT IS THIS CLASS?: Root checked exception and domain-specific checked
 * subclasses for validation, cycles, step execution failures, and timeouts.
 */
public class SteadyStateException extends Exception {
    public SteadyStateException(String message) {
        super(message);
    }

    public static class InvalidJobException extends SteadyStateException {
        public InvalidJobException(String message) {
            super(message);
        }
    }

    public static class CycleDetectedException extends InvalidJobException {
        public CycleDetectedException(String message) {
            super(message);
        }
    }

    public static class StepExecutionException extends SteadyStateException {
        public StepExecutionException(String message) {
            super(message);
        }
    }

    public static class StepTimeoutException extends SteadyStateException {
        public StepTimeoutException(String message) {
            super(message);
        }
    }
}
