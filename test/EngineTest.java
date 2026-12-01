import app.PlainTextReportFormatter;
import app.SampleJobs;
import core.DependencyGraph;
import core.Job;
import core.JobRun;
import core.RunDAO;
import core.RunEvent;
import core.RunListener;
import core.SteadyStateException.CycleDetectedException;
import core.SteadyStateException.InvalidJobException;
import core.SteadyStateException.StepExecutionException;
import core.Step;
import core.StepDefinition;
import core.StepStatus;
import engine.JobEngine;
import io.InMemoryRunDAO;
import steps.AbstractStep;
import steps.FailurePolicy;
import steps.RetryPolicy;
import steps.SchedulingStrategy;
import steps.SleepStep;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * CLASS: EngineTest
 * SYLLABUS TOPIC: Unit 6 Automated End-to-End Verification & Stress Testing
 * WHAT IS THIS CLASS?: Verifies validation, parallel DAG execution, retries,
 * timeout interruption, FailFast propagation, reporting, and multi-run stability.
 */
public class EngineTest {
    private static class EventLogListener implements RunListener {
        private final List<RunEvent> history = new ArrayList<>();

        @Override
        public synchronized void onEvent(RunEvent event) {
            history.add(event);
        }

        public synchronized List<RunEvent> getHistory() {
            return new ArrayList<>(history);
        }

        public synchronized boolean hasEvent(RunEvent.Type type, String stepId) {
            for (RunEvent e : history) {
                if (e.getType() == type && e.getStepId().equals(stepId)) {
                    return true;
                }
            }
            return false;
        }
    }

    private static void assertEqual(Object expected, Object actual, String label) {
        if (!expected.equals(actual)) {
            throw new RuntimeException(
                    "FAILED [" + label + "]: expected=" + expected + ", actual=" + actual);
        }
    }

    private static void assertTrue(boolean condition, String label) {
        if (!condition) {
            throw new RuntimeException("FAILED [" + label + "]");
        }
    }

    private static StepDefinition step(String id, Step task, int retries,
            int timeoutSeconds, String... deps) {
        List<String> depList = (deps.length == 0)
                ? Collections.<String>emptyList()
                : Arrays.asList(deps);
        return new StepDefinition(id, task, depList, retries, timeoutSeconds);
    }

    private static void testValidation() throws Exception {
        // 1. Cycle detection via DependencyGraph.from and JobEngine.execute
        boolean cycleCaught = false;
        try {
            DependencyGraph.from(SampleJobs.cyclicJob());
        } catch (CycleDetectedException e) {
            cycleCaught = true;
        }
        assertTrue(cycleCaught, "cycle detected by DependencyGraph");

        JobEngine engine = new JobEngine(
                2,
                new RetryPolicy.FixedDelay(50L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                new InMemoryRunDAO());
        boolean engineCycleCaught = false;
        try {
            engine.execute(SampleJobs.cyclicJob());
        } catch (CycleDetectedException e) {
            engineCycleCaught = true;
        }
        assertTrue(engineCycleCaught, "cycle rejected by JobEngine");

        // 2. Empty job
        boolean emptyCaught = false;
        try {
            DependencyGraph.from(new Job("empty-job"));
        } catch (InvalidJobException e) {
            emptyCaught = true;
        }
        assertTrue(emptyCaught, "empty job rejected");

        // 3. Self-loop
        Job selfLoop = new Job("self-loop");
        selfLoop.addStep(step("a", new SleepStep("a", 10), 0, 5, "a"));
        boolean selfLoopCaught = false;
        try {
            DependencyGraph.from(selfLoop);
        } catch (InvalidJobException e) {
            selfLoopCaught = true;
        }
        assertTrue(selfLoopCaught, "self-loop rejected");

        // 4. Missing dependency
        Job missingDep = new Job("missing-dep");
        missingDep.addStep(step("b", new SleepStep("b", 10), 0, 5, "does_not_exist"));
        boolean missingCaught = false;
        try {
            DependencyGraph.from(missingDep);
        } catch (InvalidJobException e) {
            missingCaught = true;
        }
        assertTrue(missingCaught, "missing dependency rejected");
    }

    private static void testColdChainParallelAndReport() throws Exception {
        RunDAO dao = new InMemoryRunDAO();
        EventLogListener listener = new EventLogListener();
        JobEngine engine = new JobEngine(
                3,
                new RetryPolicy.FixedDelay(50L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                dao);
        engine.addListener(listener);

        JobRun run = engine.execute(SampleJobs.coldChainPipeline());
        assertEqual(JobRun.Status.SUCCEEDED, run.getStatus(), "cold-chain status");
        assertEqual(StepStatus.SUCCEEDED, run.getStepRun("generate_readings").getStatus(), "generate_readings");
        assertEqual(StepStatus.SUCCEEDED, run.getStepRun("clean_data").getStatus(), "clean_data");
        assertEqual(StepStatus.SUCCEEDED, run.getStepRun("compute_stats").getStatus(), "compute_stats");
        assertEqual(StepStatus.SUCCEEDED, run.getStepRun("detect_anomalies").getStatus(), "detect_anomalies");
        assertEqual(StepStatus.SUCCEEDED, run.getStepRun("write_report").getStatus(), "write_report");

        assertEqual(run, dao.findById(run.getRunId()), "dao findById");
        assertEqual(1, dao.findAll().size(), "dao count");

        List<RunEvent> history = listener.getHistory();
        assertTrue(!history.isEmpty(), "events recorded");
        assertEqual(RunEvent.Type.RUN_STARTED, history.get(0).getType(), "first event RUN_STARTED");
        assertEqual(RunEvent.Type.RUN_FINISHED, history.get(history.size() - 1).getType(), "last event RUN_FINISHED");
        assertTrue(listener.hasEvent(RunEvent.Type.STEP_SUCCEEDED, "write_report"), "write_report succeeded event");

        String report = new PlainTextReportFormatter().format(run);
        assertTrue(report.contains("cold-chain-pipeline"), "report contains job name");
        assertTrue(report.contains(run.getRunId()), "report contains run id");
        assertTrue(report.contains("succeeded 5, failed 0, skipped 0"), "report summary counts");
    }

    private static void testRetryRecovery() throws Exception {
        final int[] calls = { 0 };
        Step failTwiceStep = new AbstractStep("flaky_step") {
            @Override
            protected String doWork() throws Exception {
                calls[0]++;
                if (calls[0] < 3) {
                    throw new StepExecutionException("transient failure #" + calls[0]);
                }
                return "recovered on attempt 3";
            }
        };

        Job job = new Job("deterministic-retry-job");
        job.addStep(step("flaky_step", failTwiceStep, 2, 5));
        job.addStep(step("downstream", new SleepStep("downstream", 30), 0, 5, "flaky_step"));

        RunDAO dao = new InMemoryRunDAO();
        EventLogListener listener = new EventLogListener();
        JobEngine engine = new JobEngine(
                2,
                new RetryPolicy.FixedDelay(50L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                dao);
        engine.addListener(listener);

        JobRun run = engine.execute(job);
        assertEqual(JobRun.Status.SUCCEEDED, run.getStatus(), "retry job status");
        assertEqual(StepStatus.SUCCEEDED, run.getStepRun("flaky_step").getStatus(), "flaky_step succeeded");
        assertEqual(3, run.getStepRun("flaky_step").getAttempts(), "flaky_step attempts");
        assertEqual(StepStatus.SUCCEEDED, run.getStepRun("downstream").getStatus(), "downstream succeeded");
        assertTrue(listener.hasEvent(RunEvent.Type.STEP_RETRY_SCHEDULED, "flaky_step"), "retry scheduled event");
        assertTrue(listener.hasEvent(RunEvent.Type.STEP_SUCCEEDED, "flaky_step"), "flaky_step succeeded event");
    }

    private static void testTimeoutAndSkipDependents() throws Exception {
        RunDAO dao = new InMemoryRunDAO();
        EventLogListener listener = new EventLogListener();
        JobEngine engine = new JobEngine(
                2,
                new RetryPolicy.FixedDelay(50L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                dao);
        engine.addListener(listener);

        JobRun run = engine.execute(SampleJobs.hangingPipeline());
        assertEqual(JobRun.Status.PARTIALLY_FAILED, run.getStatus(), "hanging pipeline status");
        assertEqual(StepStatus.SUCCEEDED, run.getStepRun("prepare").getStatus(), "prepare succeeded");
        assertEqual(StepStatus.FAILED, run.getStepRun("slow_export").getStatus(), "slow_export failed");
        assertEqual(2, run.getStepRun("slow_export").getAttempts(), "slow_export attempts");
        assertTrue(run.getStepRun("slow_export").getLastError() != null
                && run.getStepRun("slow_export").getLastError().contains("timed out"),
                "slow_export timeout message");
        assertEqual(StepStatus.SKIPPED, run.getStepRun("notify").getStatus(), "notify skipped");
        assertTrue(listener.hasEvent(RunEvent.Type.STEP_FAILED, "slow_export"), "slow_export failed event");
        assertTrue(listener.hasEvent(RunEvent.Type.STEP_SKIPPED, "notify"), "notify skipped event");
    }

    private static void testFailFastCrossBranch() throws Exception {
        final Object gate = new Object();
        final boolean[] slowStarted = { false };

        Step slowRoot = new AbstractStep("slow_root") {
            @Override
            protected String doWork() throws Exception {
                synchronized (gate) {
                    slowStarted[0] = true;
                    gate.notifyAll();
                }
                Thread.sleep(250L);
                return "slow_root done";
            }
        };

        Step fastFail = new AbstractStep("fast_fail") {
            @Override
            protected String doWork() throws Exception {
                synchronized (gate) {
                    while (!slowStarted[0]) {
                        gate.wait();
                    }
                }
                throw new StepExecutionException("fatal branch error");
            }
        };

        Job job = new Job("fail-fast-job");
        job.addStep(step("slow_root", slowRoot, 0, 5));
        job.addStep(step("fast_fail", fastFail, 0, 5));
        job.addStep(step("cross_branch_child", new SleepStep("cross_branch_child", 30), 0, 5, "slow_root"));
        job.addStep(step("same_branch_child", new SleepStep("same_branch_child", 30), 0, 5, "fast_fail"));

        RunDAO dao = new InMemoryRunDAO();
        EventLogListener listener = new EventLogListener();
        JobEngine engine = new JobEngine(
                2,
                new RetryPolicy.FixedDelay(50L),
                new FailurePolicy.FailFast(),
                new SchedulingStrategy.Alphabetical(),
                dao);
        engine.addListener(listener);

        JobRun run = engine.execute(job);
        assertEqual(JobRun.Status.PARTIALLY_FAILED, run.getStatus(), "fail-fast status");
        assertEqual(StepStatus.SUCCEEDED, run.getStepRun("slow_root").getStatus(), "slow_root succeeded");
        assertEqual(StepStatus.FAILED, run.getStepRun("fast_fail").getStatus(), "fast_fail failed");
        assertEqual(StepStatus.SKIPPED, run.getStepRun("cross_branch_child").getStatus(), "cross-branch skipped");
        assertEqual(StepStatus.SKIPPED, run.getStepRun("same_branch_child").getStatus(), "same-branch skipped");
        assertTrue(listener.hasEvent(RunEvent.Type.STEP_SKIPPED, "cross_branch_child"), "cross-branch skip event");
        assertTrue(listener.hasEvent(RunEvent.Type.STEP_SKIPPED, "same_branch_child"), "same-branch skip event");
    }

    private static void testTenRunStress() throws Exception {
        RunDAO dao = new InMemoryRunDAO();
        JobEngine engine = new JobEngine(
                3,
                new RetryPolicy.FixedDelay(20L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                dao);

        for (int i = 1; i <= 10; i++) {
            Job job = new Job("stress-dag-" + i);
            job.addStep(step("root", new SleepStep("root", 20), 0, 5));
            job.addStep(step("branch_a", new SleepStep("branch_a", 40), 0, 5, "root"));
            job.addStep(step("branch_b", new SleepStep("branch_b", 40), 0, 5, "root"));
            job.addStep(step("join", new SleepStep("join", 20), 0, 5, "branch_a", "branch_b"));

            JobRun run = engine.execute(job);
            assertEqual(JobRun.Status.SUCCEEDED, run.getStatus(), "stress run " + i);
            assertEqual(StepStatus.SUCCEEDED, run.getStepRun("join").getStatus(), "stress join " + i);
        }
        assertEqual(10, dao.findAll().size(), "stress dao count");
    }

    public static void main(String[] args) throws Exception {
        testValidation();
        testColdChainParallelAndReport();
        testRetryRecovery();
        testTimeoutAndSkipDependents();
        testFailFastCrossBranch();
        testTenRunStress();
        System.out.println("EngineTest: PASS (all 6 suites verified)");
    }
}
