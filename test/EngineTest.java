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
import core.StepRun;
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
 * SYLLABUS TOPIC: Unit 6 - Automated End-to-End Verification & Stress Testing
 * WHAT IS THIS CLASS?: Verifies validation, parallel DAG execution, retries,
 * timeout interruption, FailFast propagation, reporting, and multi-run stability.
 */
public class EngineTest {
    /**
     * Test spy recording every RunEvent emitted during a run.
     */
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

    private static void check(boolean condition, String message) {
        if (!condition) {
            throw new RuntimeException("ASSERTION FAILED: " + message);
        }
    }

    public static void main(String[] args) throws Exception {
        testValidationAndCycles();
        testColdChainParallelDag();
        testDeterministicRetries();
        testTimeoutAndSkipDependents();
        testFailFastPolicy();
        testTenRunStress();
        testCrashRecoveryResume();
        System.out.println("PASS: EngineTest (all 7 end-to-end test suites succeeded)");
    }

    private static void testValidationAndCycles() throws Exception {
        boolean cycleCaught = false;
        try {
            DependencyGraph.from(SampleJobs.cyclicJob());
        } catch (CycleDetectedException e) {
            cycleCaught = true;
        }
        check(cycleCaught, "cyclicJob must throw CycleDetectedException");

        boolean emptyCaught = false;
        try {
            DependencyGraph.from(new Job("empty"));
        } catch (InvalidJobException e) {
            emptyCaught = true;
        }
        check(emptyCaught, "empty job must throw InvalidJobException");

        boolean selfLoopCaught = false;
        try {
            Job self = new Job("self-loop");
            self.addStep(new StepDefinition("x", new SleepStep("x", 10),
                    Collections.singletonList("x"), 0, 5));
            DependencyGraph.from(self);
        } catch (InvalidJobException e) {
            selfLoopCaught = true;
        }
        check(selfLoopCaught, "self-loop must throw InvalidJobException");

        boolean missingCaught = false;
        try {
            Job missing = new Job("missing-dep");
            missing.addStep(new StepDefinition("x", new SleepStep("x", 10),
                    Collections.singletonList("ghost"), 0, 5));
            DependencyGraph.from(missing);
        } catch (InvalidJobException e) {
            missingCaught = true;
        }
        check(missingCaught, "missing prerequisite must throw InvalidJobException");

        DependencyGraph graph = DependencyGraph.from(SampleJobs.coldChainPipeline());
        check(graph.dependenciesOf("unknown").isEmpty(),
                "unknown step dependenciesOf should return empty list");
        check(graph.dependentsOf("unknown").isEmpty(),
                "unknown step dependentsOf should return empty list");
        check(graph.transitiveDependentsOf("unknown").isEmpty(),
                "unknown step transitiveDependentsOf should return empty set");
    }

    private static void testColdChainParallelDag() throws Exception {
        RunDAO dao = new InMemoryRunDAO();
        JobEngine engine = new JobEngine(
                3,
                new RetryPolicy.FixedDelay(100L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                dao);
        EventLogListener spy = new EventLogListener();
        engine.addListener(spy);

        JobRun run = engine.execute(SampleJobs.coldChainPipeline());
        check(run.getStatus() == JobRun.Status.SUCCEEDED,
                "coldChainPipeline should finish SUCCEEDED");
        check(dao.findById(run.getRunId()) == run, "DAO must store run");
        check(spy.hasEvent(RunEvent.Type.RUN_STARTED, "-"), "RUN_STARTED emitted");
        check(spy.hasEvent(RunEvent.Type.RUN_FINISHED, "-"), "RUN_FINISHED emitted");

        String report = new PlainTextReportFormatter().format(run);
        check(report.contains("cold-chain-pipeline") && report.contains("SUCCEEDED"),
                "PlainTextReportFormatter must include job name and status");
    }

    private static void testDeterministicRetries() throws Exception {
        final int[] count = { 0 };
        Step failTwiceStep = new AbstractStep("flaky_once") {
            @Override
            protected String doWork() throws Exception {
                count[0]++;
                if (count[0] <= 2) {
                    throw new StepExecutionException("temporary failure #" + count[0]);
                }
                return "recovered on attempt 3";
            }
        };

        Job job = new Job("deterministic-retry-job");
        job.addStep(new StepDefinition("step1", failTwiceStep,
                Collections.<String>emptyList(), 3, 5));

        RunDAO dao = new InMemoryRunDAO();
        JobEngine engine = new JobEngine(
                2,
                new RetryPolicy.FixedDelay(50L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                dao);
        EventLogListener spy = new EventLogListener();
        engine.addListener(spy);

        JobRun run = engine.execute(job);
        check(run.getStatus() == JobRun.Status.SUCCEEDED,
                "step should recover on attempt 3");
        check(run.getStepRun("step1").getAttempts() == 3,
                "attempts must equal 3");
        check(spy.hasEvent(RunEvent.Type.STEP_RETRY_SCHEDULED, "step1"),
                "STEP_RETRY_SCHEDULED event must be emitted");
    }

    private static void testTimeoutAndSkipDependents() throws Exception {
        RunDAO dao = new InMemoryRunDAO();
        JobEngine engine = new JobEngine(
                2,
                new RetryPolicy.FixedDelay(100L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                dao);
        EventLogListener spy = new EventLogListener();
        engine.addListener(spy);

        JobRun run = engine.execute(SampleJobs.hangingPipeline());
        check(run.getStatus() == JobRun.Status.PARTIALLY_FAILED,
                "hangingPipeline must end PARTIALLY_FAILED");
        check(run.getStepRun("prepare").getStatus() == StepStatus.SUCCEEDED,
                "prepare must succeed");
        check(run.getStepRun("slow_export").getStatus() == StepStatus.FAILED,
                "slow_export must fail on timeout");
        check(run.getStepRun("slow_export").getAttempts() == 2,
                "slow_export with maxRetries=1 must run 2 attempts");
        check(run.getStepRun("slow_export").getLastError().contains("timed out"),
                "lastError must record timeout message");
        check(run.getStepRun("notify").getStatus() == StepStatus.SKIPPED,
                "notify must be SKIPPED after slow_export fails");
        check(spy.hasEvent(RunEvent.Type.STEP_SKIPPED, "notify"),
                "STEP_SKIPPED event must be emitted for notify");
    }

    private static void testFailFastPolicy() throws Exception {
        Step alwaysFail = new AbstractStep("boom") {
            @Override
            protected String doWork() throws Exception {
                throw new StepExecutionException("permanent failure");
            }
        };

        Job job = new Job("fail-fast-job");
        job.addStep(new StepDefinition("a_fail", alwaysFail,
                Collections.<String>emptyList(), 0, 5));
        job.addStep(new StepDefinition("b_slow", new SleepStep("b_slow", 300),
                Collections.<String>emptyList(), 0, 5));
        job.addStep(new StepDefinition("c_after_b", new SleepStep("c_after_b", 50),
                Arrays.asList("b_slow"), 0, 5));

        RunDAO dao = new InMemoryRunDAO();
        JobEngine engine = new JobEngine(
                2,
                new RetryPolicy.FixedDelay(50L),
                new FailurePolicy.FailFast(),
                new SchedulingStrategy.Alphabetical(),
                dao);

        JobRun run = engine.execute(job);
        check(run.getStepRun("a_fail").getStatus() == StepStatus.FAILED,
                "a_fail must fail");
        check(run.getStepRun("c_after_b").getStatus() == StepStatus.SKIPPED,
                "FailFast must skip unstarted c_after_b even though it does not depend on a_fail");
    }

    private static void testTenRunStress() throws Exception {
        RunDAO dao = new InMemoryRunDAO();
        JobEngine engine = new JobEngine(
                3,
                new RetryPolicy.FixedDelay(20L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.ShortestTimeoutFirst(),
                dao);

        for (int i = 0; i < 10; i++) {
            Job job = new Job("stress-" + i);
            job.addStep(new StepDefinition("root", new SleepStep("root", 20),
                    Collections.<String>emptyList(), 0, 5));
            job.addStep(new StepDefinition("left", new SleepStep("left", 30),
                    Collections.singletonList("root"), 0, 5));
            job.addStep(new StepDefinition("right", new SleepStep("right", 25),
                    Collections.singletonList("root"), 0, 5));
            job.addStep(new StepDefinition("join", new SleepStep("join", 15),
                    Arrays.asList("left", "right"), 0, 5));

            JobRun run = engine.execute(job);
            check(run.getStatus() == JobRun.Status.SUCCEEDED,
                    "stress run " + i + " must succeed");
        }
        check(dao.findAll().size() == 10, "DAO must contain all 10 stress runs");
    }

    private static void testCrashRecoveryResume() throws Exception {
        final int[] s1Runs = { 0 };
        Job job = new Job("engine-resume-test");
        job.addStep(new StepDefinition("s1", new AbstractStep("s1") {
            @Override
            protected String doWork() {
                synchronized (s1Runs) {
                    s1Runs[0]++;
                }
                return "s1 done";
            }
        }, Collections.<String>emptyList(), 0, 5));
        job.addStep(new StepDefinition("s2", new SleepStep("s2", 40),
                Collections.singletonList("s1"), 0, 5));
        job.addStep(new StepDefinition("s3", new SleepStep("s3", 40),
                Collections.singletonList("s2"), 0, 5));

        List<StepRun> persisted = Arrays.asList(
                StepRun.fromDatabase("s1", StepStatus.SUCCEEDED, 1, 100L, 120L, null),
                StepRun.fromDatabase("s2", StepStatus.RUNNING, 1, 125L, 0L, null),
                StepRun.fromDatabase("s3", StepStatus.PENDING, 0, 0L, 0L, null));
        JobRun crashed = JobRun.fromDatabase(
                "RUN-ENG-CRASH", "engine-resume-test", JobRun.Status.RUNNING,
                100L, 0L, persisted);

        RunDAO dao = new InMemoryRunDAO();
        JobEngine engine = new JobEngine(
                2,
                new RetryPolicy.FixedDelay(20L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                dao);

        Job wrongJob = new Job("mismatched");
        wrongJob.addStep(new StepDefinition("other", new SleepStep("other", 10),
                Collections.<String>emptyList(), 0, 5));
        boolean mismatchCaught = false;
        try {
            engine.resume(crashed, wrongJob);
        } catch (InvalidJobException e) {
            mismatchCaught = true;
        }
        check(mismatchCaught, "resume must reject mismatched blueprint");

        JobRun resumed = engine.resume(crashed, job);
        check(resumed.getStatus() == JobRun.Status.SUCCEEDED, "resumed run must succeed");
        check(resumed.getStartedAt() == 100L, "resume must keep original startedAt");
        check(s1Runs[0] == 0, "already SUCCEEDED step s1 must not re-run");
        check(resumed.getStepRun("s2").getStatus() == StepStatus.SUCCEEDED, "s2 must finish");
        check(resumed.getStepRun("s3").getStatus() == StepStatus.SUCCEEDED, "s3 must finish");
    }
}
