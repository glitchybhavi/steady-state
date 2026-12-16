import app.PlainTextReportFormatter;
import app.StreamAnalyticsFormatter;
import core.Job;
import core.JobRun;
import core.Repository;
import core.RunDAO;
import core.SteadyStateException.CycleDetectedException;
import core.SteadyStateException.InvalidJobException;
import core.StepDefinition;
import core.StepRun;
import core.StepStatus;
import engine.JobEngine;
import io.CsvJobLoader;
import io.CsvReportExporter;
import io.DBConnection;
import io.InMemoryRunDAO;
import io.JdbcRunDAO;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import steps.AbstractStep;
import steps.FailurePolicy;
import steps.RetryPolicy;
import steps.SchedulingStrategy;
import steps.SleepStep;

/**
 * CLASS: Phase2Test
 * SYLLABUS TOPIC: Unit 4, 5 & 6 - CE-4 End-to-End Verification Suite
 * WHAT IS THIS CLASS?: Verifies Repository<T> CRUD, CsvJobLoader, CsvReportExporter,
 * StreamAnalyticsFormatter, JobEngine.resume() crash recovery, and optional JdbcRunDAO.
 */
public class Phase2Test {
    private static class SafeCount {
        private int value = 0;

        public synchronized void increment() {
            value++;
        }

        public synchronized int get() {
            return value;
        }
    }

    private static void check(boolean condition, String label) {
        if (!condition) {
            throw new RuntimeException("ASSERTION FAILED [" + label + "]");
        }
    }

    public static void main(String[] args) throws Exception {
        // 1. Generic Repository<T> & InMemoryRunDAO CRUD
        InMemoryRunDAO inMem = new InMemoryRunDAO();
        Repository<JobRun> repo = inMem;
        JobEngine engine = new JobEngine(
                2,
                new RetryPolicy.FixedDelay(25L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                inMem);

        CsvJobLoader loader = new CsvJobLoader();
        Job csvJob = loader.load("data/sample_pipeline.csv");
        JobRun csvRun = engine.execute(csvJob);
        check(csvRun.getStatus() == JobRun.Status.SUCCEEDED, "sample_pipeline.csv SUCCEEDED");
        check(repo.findById(csvRun.getRunId()) != null, "Repository findById");
        check(inMem.findByJobName("sample_pipeline").size() == 1, "findByJobName match");
        check(new PlainTextReportFormatter().format(csvRun).contains("sample_pipeline"),
                "PlainTextReportFormatter uses jobName");

        // 2. CsvJobLoader validation: malformed row & cyclic CSV rejection
        File badCsv = File.createTempFile("steadystate_bad_", ".csv");
        badCsv.deleteOnExit();
        try (BufferedWriter w = new BufferedWriter(new FileWriter(badCsv))) {
            w.write("bad_step,SLEEP,100,not_an_int,5,\n");
        }
        boolean malformedRejected = false;
        try {
            loader.load(badCsv.getAbsolutePath());
        } catch (InvalidJobException e) {
            malformedRejected = true;
        }
        check(malformedRejected, "malformed CSV rejected");

        File cycCsv = File.createTempFile("steadystate_cyc_", ".csv");
        cycCsv.deleteOnExit();
        try (BufferedWriter w = new BufferedWriter(new FileWriter(cycCsv))) {
            w.write("x,SLEEP,50,0,5,y\n");
            w.write("y,SLEEP,50,0,5,x\n");
        }
        boolean cycleRejected = false;
        try {
            loader.load(cycCsv.getAbsolutePath());
        } catch (CycleDetectedException e) {
            cycleRejected = true;
        }
        check(cycleRejected, "cyclic CSV rejected");

        // 3. CsvReportExporter write & read-back check
        CsvReportExporter exporter = new CsvReportExporter();
        String runCsvPath = "reports/test_" + csvRun.getRunId() + ".csv";
        String allCsvPath = "reports/test_all_runs.csv";
        exporter.exportRun(csvRun, runCsvPath);
        exporter.exportAllRuns(repo.findAll(), allCsvPath);

        List<String> exportedLines = readAllLines(runCsvPath);
        check(exportedLines.size() == 6, "exported run CSV has header + 5 steps");
        check(exportedLines.get(0).startsWith("run_id,job_name"), "run CSV header");
        check(readAllLines(allCsvPath).size() >= 2, "all runs CSV has rows");
        new File(runCsvPath).delete();
        new File(allCsvPath).delete();

        // 4. StreamAnalyticsFormatter & PlainTextReportFormatter crashed-run guard
        StreamAnalyticsFormatter streamFmt = new StreamAnalyticsFormatter();
        String singleAnalytics = streamFmt.format(csvRun);
        check(singleAnalytics.contains("STREAM ANALYTICS: sample_pipeline"), "stream single header");
        check(singleAnalytics.contains("Succeeded: 5"), "stream succeeded count");

        JobRun failedSynthetic = JobRun.fromDatabase(
                "RUN-SYN-1", "fail-demo", JobRun.Status.FAILED, 100L, 250L,
                Collections.singletonList(
                        StepRun.fromDatabase("step1", StepStatus.FAILED, 2, 100L, 250L, "boom")));
        inMem.save(failedSynthetic);

        String dashboard = streamFmt.formatHistoryDashboard(inMem.findAll());
        check(dashboard.contains("Total Runs: 2") && dashboard.contains("Succeeded: 1"),
                "stream dashboard totals");

        List<JobRun> onlyFailed = streamFmt.filterRuns(
                inMem.findAll(), r -> r.getStatus() == JobRun.Status.FAILED);
        check(onlyFailed.size() == 1 && "RUN-SYN-1".equals(onlyFailed.get(0).getRunId()),
                "Predicate filterRuns");

        check(repo.deleteById("RUN-SYN-1"), "Repository deleteById true");
        check(!repo.deleteById("RUN-SYN-1"), "Repository deleteById false after delete");

        // 5. JobEngine.resume() crash recovery + blueprint validation + mid-run checkpoints
        final SafeCount s1Executions = new SafeCount();
        Job recoverJob = new Job("crash-recovery-job");
        recoverJob.addStep(new StepDefinition("s1", new AbstractStep("s1") {
            @Override
            protected String doWork() {
                s1Executions.increment();
                return "s1-ran";
            }
        }, Collections.<String>emptyList(), 0, 5));
        recoverJob.addStep(new StepDefinition("s2", new SleepStep("s2", 50),
                Collections.singletonList("s1"), 0, 5));
        recoverJob.addStep(new StepDefinition("s3", new SleepStep("s3", 50),
                Collections.singletonList("s2"), 0, 5));

        List<StepRun> crashedSteps = Arrays.asList(
                StepRun.fromDatabase("s1", StepStatus.SUCCEEDED, 1, 10L, 20L, null),
                StepRun.fromDatabase("s2", StepStatus.RUNNING, 1, 25L, 0L, null),
                StepRun.fromDatabase("s3", StepStatus.PENDING, 0, 0L, 0L, null));
        JobRun crashedRun = JobRun.fromDatabase(
                "RUN-CRASH-1", "crash-recovery-job", JobRun.Status.RUNNING, 10L, 0L, crashedSteps);

        // Crashed run with endedAt == 0 must format with 0 ms (never negative)
        String crashedReport = new PlainTextReportFormatter().format(crashedRun);
        check(crashedReport.contains("| 0 ms"), "PlainTextReportFormatter guards negative duration");

        // Mismatched blueprint must throw InvalidJobException instead of hanging
        Job wrongJob = new Job("wrong-blueprint");
        wrongJob.addStep(new StepDefinition("other_step", new SleepStep("other_step", 10),
                Collections.<String>emptyList(), 0, 5));
        boolean mismatchRejected = false;
        try {
            engine.resume(crashedRun, wrongJob);
        } catch (InvalidJobException e) {
            mismatchRejected = true;
        }
        check(mismatchRejected, "resume rejects mismatched blueprint");

        final SafeCount saveCount = new SafeCount();
        RunDAO checkpointSpyDao = new RunDAO() {
            @Override
            public void save(JobRun r) {
                saveCount.increment();
                inMem.save(r);
            }

            @Override
            public JobRun findById(String id) {
                return inMem.findById(id);
            }

            @Override
            public List<JobRun> findAll() {
                return inMem.findAll();
            }

            @Override
            public boolean deleteById(String id) {
                return inMem.deleteById(id);
            }

            @Override
            public List<JobRun> findByJobName(String n) {
                return inMem.findByJobName(n);
            }
        };

        JobEngine recoveryEngine = new JobEngine(
                2,
                new RetryPolicy.FixedDelay(20L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                checkpointSpyDao);

        JobRun resumed = recoveryEngine.resume(crashedRun, recoverJob);
        check(resumed.getStatus() == JobRun.Status.SUCCEEDED, "resumed SUCCEEDED");
        check(resumed.getStartedAt() == 10L, "resume preserves original startedAt");
        check(s1Executions.get() == 0, "already SUCCEEDED step s1 NOT re-executed");
        check(resumed.getStepRun("s2").getStatus() == StepStatus.SUCCEEDED, "s2 completed");
        check(resumed.getStepRun("s3").getStatus() == StepStatus.SUCCEEDED, "s3 completed");
        check(saveCount.get() >= 6, "mid-run checkpoints persisted via RunDAO");

        // 6. Optional live JdbcRunDAO CRUD + metadata test
        if (DBConnection.isConfigured()) {
            DBConnection.initSchema();
            JdbcRunDAO jdbcDao = new JdbcRunDAO();
            jdbcDao.save(resumed);
            JobRun loaded = jdbcDao.findById(resumed.getRunId());
            check(loaded != null && loaded.getStepRuns().size() == 3, "JdbcRunDAO round-trip");
            check(!jdbcDao.findByJobName("crash-recovery-job").isEmpty(), "JdbcRunDAO findByJobName");
            DBConnection.printDatabaseInfo();
            jdbcDao.printSchemaMetadata();
            check(jdbcDao.deleteById(resumed.getRunId()), "JdbcRunDAO deleteById");
        } else {
            System.out.println("JdbcRunDAO live test skipped (config/database.properties not configured).");
        }

        System.out.println("PASS: Phase2Test (all 6 CE-4 test suites succeeded)");
    }

    private static List<String> readAllLines(String path) throws Exception {
        List<String> lines = new ArrayList<>();
        try (BufferedReader br = new BufferedReader(new FileReader(path))) {
            String line;
            while ((line = br.readLine()) != null) {
                lines.add(line);
            }
        }
        return lines;
    }
}
