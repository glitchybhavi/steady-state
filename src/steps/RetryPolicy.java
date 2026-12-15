package steps;

/**
 * INTERFACE: RetryPolicy
 * SYLLABUS TOPIC: Unit 1 - Interfaces & Strategy Pattern
 * WHAT IS THIS CLASS?: Decides whether a failed step should retry and calculates
 * the pause duration before the next attempt.
 */
public interface RetryPolicy {
    boolean shouldRetry(int attemptsMade, int maxRetries);

    long delayMillis(int attemptsMade);

    /**
     * Retries failed steps after a fixed pause duration.
     */
    class FixedDelay implements RetryPolicy {
        private final long delay;

        public FixedDelay(long delayMillis) {
            this.delay = delayMillis;
        }

        @Override
        public boolean shouldRetry(int attemptsMade, int maxRetries) {
            return attemptsMade <= maxRetries;
        }

        @Override
        public long delayMillis(int attemptsMade) {
            return delay;
        }
    }

    /**
     * Doubles retry wait time after each failure up to capMillis.
     */
    class ExponentialBackoff implements RetryPolicy {
        private final long baseMillis;
        private final long capMillis;

        public ExponentialBackoff(long baseMillis, long capMillis) {
            this.baseMillis = baseMillis;
            this.capMillis = capMillis;
        }

        @Override
        public boolean shouldRetry(int attemptsMade, int maxRetries) {
            return attemptsMade <= maxRetries;
        }

        @Override
        public long delayMillis(int attemptsMade) {
            long delay = baseMillis;
            for (int i = 1; i < attemptsMade; i++) {
                delay = delay * 2;
                if (delay >= capMillis) {
                    return capMillis;
                }
            }
            return Math.min(delay, capMillis);
        }
    }
}
