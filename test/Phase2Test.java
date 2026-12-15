import app.PlainTextReportFormatter;
import app.StreamAnalyticsFormatter;
import core.Job;
import core.JobRun;
import core.Repository;
import core.SteadyStateException.CycleDetectedException;
import core.SteadyStateException.InvalidJobException;
import core.StepRun;
import core.StepStatus;
import engine.JobEngine;
import io.CsvJobLoader;
import io.CsvReportExporter;
import io.InMemoryRunDAO;
import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileReader;
import java.io.FileWriter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import steps.FailurePolicy;
import steps.RetryPolicy;
import steps.SchedulingStrategy;

/**
 * CLASS: Phase2Test
 * SYLLABUS TOPIC: Unit 4, 5 & 6 - CE-4 Verification Suite (Generics, CSV I/O & Streams)
 * WHAT IS THIS CLASS?: Verifies Repository<T> CRUD, CsvJobLoader, CsvReportExporter,
 * and StreamAnalyticsFormatter.
 */
public class Phase2Test {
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

        // 4. StreamAnalyticsFormatter checks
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

        System.out.println("PASS: Phase2Test (suites 1-4 succeeded)");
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
