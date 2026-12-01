import core.DependencyGraph;
import core.Job;
import core.StepDefinition;
import steps.FailurePolicy;
import steps.RetryPolicy;
import steps.SchedulingStrategy;
import steps.SleepStep;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * CLASS: PolicyCheck
 * SYLLABUS TOPIC: Unit 6 Standalone Unit Verification
 * WHAT IS THIS CLASS?: Verifies RetryPolicy, FailurePolicy, and SchedulingStrategy.
 */
public class PolicyCheck {

    private static void assertEqual(Object expected, Object actual, String label) {
        if (!expected.equals(actual)) {
            throw new RuntimeException("FAILED [" + label + "]: expected=" + expected + ", actual=" + actual);
        }
    }

    public static void main(String[] args) throws Exception {
        RetryPolicy fixed = new RetryPolicy.FixedDelay(500L);
        assertEqual(true, fixed.shouldRetry(1, 2), "fixed shouldRetry 1<=2");
        assertEqual(true, fixed.shouldRetry(2, 2), "fixed shouldRetry 2<=2");
        assertEqual(false, fixed.shouldRetry(3, 2), "fixed shouldRetry 3<=2");
        assertEqual(500L, fixed.delayMillis(3), "fixed delay");

        RetryPolicy backoff = new RetryPolicy.ExponentialBackoff(500L, 4000L);
        long[] expectedDelays = { 500L, 1000L, 2000L, 4000L, 4000L };
        for (int attempt = 1; attempt <= expectedDelays.length; attempt++) {
            long delay = backoff.delayMillis(attempt);
            assertEqual(expectedDelays[attempt - 1], delay, "backoff attempt " + attempt);
        }
        // ... FailurePolicy and SchedulingStrategy checks clipped in original PDF export
    }
}
