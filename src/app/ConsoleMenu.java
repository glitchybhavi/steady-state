package app;

import core.Job;
import core.JobRun;
import core.RunDAO;
import core.SteadyStateException.InvalidJobException;
import engine.JobEngine;
import engine.RaceConditionDemo;
import io.CsvJobLoader;
import io.CsvReportExporter;
import io.DBConnection;
import io.JdbcRunDAO;
import java.io.IOException;
import java.util.List;
import java.util.Scanner;

/**
 * CLASS: ConsoleMenu
 * SYLLABUS TOPIC: Unit 1 & 6 - Defensive Scanner Menu, CRUD, CSV & Stream Analytics
 * WHAT IS THIS CLASS?: Interactive 10-option CE-4 console UI supporting built-in
 * pipelines, CSV loading, run CRUD/resume, CSV export, Stream analytics, and DB metadata.
 */
public class ConsoleMenu {
    private final Scanner in = new Scanner(System.in);
    private final JobEngine engine;
    private final RunDAO dao;
    private final ReportFormatter plainFormatter;
    private final StreamAnalyticsFormatter streamFormatter;
    private final CsvJobLoader csvLoader;
    private final CsvReportExporter csvExporter;
    private final boolean mysqlOnline;

    public ConsoleMenu(JobEngine engine, RunDAO dao,
                       ReportFormatter plainFormatter,
                       StreamAnalyticsFormatter streamFormatter,
                       CsvJobLoader csvLoader,
                       CsvReportExporter csvExporter,
                       boolean mysqlOnline) {
        this.engine = engine;
        this.dao = dao;
        this.plainFormatter = plainFormatter;
        this.streamFormatter = streamFormatter;
        this.csvLoader = csvLoader;
        this.csvExporter = csvExporter;
        this.mysqlOnline = mysqlOnline;
    }

    public void start() {
        boolean running = true;
        while (running) {
            printMenu();
            int choice = readInt("Choose: ");
            try {
                switch (choice) {
                    case 1:
                        runJob(SampleJobs.coldChainPipeline());
                        break;
                    case 2:
                        runJob(SampleJobs.flakyPipeline());
                        break;
                    case 3:
                        runJob(SampleJobs.hangingPipeline());
                        break;
                    case 4:
                        runJob(SampleJobs.cyclicJob());
                        break;
                    case 5:
                        loadAndRunCsv();
                        break;
                    case 6:
                        managePastRuns();
                        break;
                    case 7:
                        viewAndExportReport();
                        break;
                    case 8:
                        viewStreamAnalytics();
                        break;
                    case 9:
                        RaceConditionDemo.run();
                        showDbMetadata();
                        break;
                    case 10:
                        running = false;
                        break;
                    default:
                        System.out.println("Please choose a number from 1 to 10.");
                }
            } catch (InvalidJobException e) {
                System.out.println("Job rejected: " + e.getMessage());
            } catch (IOException e) {
                System.out.println("File error: " + e.getMessage());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                running = false;
            }
        }
    }

    private void printMenu() {
        String mode = mysqlOnline ? "MySQL ONLINE" : "OFFLINE FALLBACK";
        System.out.println("\n=== STEADYSTATE ORCHESTRATOR [" + mode + "] ===");
        System.out.println("1. Run Cold-Chain Pipeline (Parallel DAG)");
        System.out.println("2. Run Flaky Pipeline (Retries)");
        System.out.println("3. Run Hanging Pipeline (Timeout & Skip)");
        System.out.println("4. Test Cyclic Job Rejection (Kahn's Check)");
        System.out.println("5. Load & Run Pipeline from CSV");
        System.out.println("6. List / Search / Resume / Delete Past Runs");
        System.out.println("7. View Run Report & Export CSV");
        System.out.println("8. View Stream Analytics Dashboard");
        System.out.println("9. Run Race Condition Demo & DB Metadata");
        System.out.println("10. Exit");
    }

    private void runJob(Job job)
            throws InvalidJobException, InterruptedException {
        JobRun run = engine.execute(job);
        System.out.println(plainFormatter.format(run));
    }

    private void loadAndRunCsv()
            throws IOException, InvalidJobException, InterruptedException {
        System.out.print("CSV path [data/sample_pipeline.csv]: ");
        String path = in.nextLine().trim();
        if (path.isEmpty()) {
            path = "data/sample_pipeline.csv";
        }
        Job job = csvLoader.load(path);
        runJob(job);
    }

    private void managePastRuns()
            throws IOException, InvalidJobException, InterruptedException {
        System.out.println("  a) List all runs");
        System.out.println("  b) Search runs by job name");
        System.out.println("  c) Resume an unfinished/crashed run");
        System.out.println("  d) Delete a run by ID");
        System.out.print("Action (a/b/c/d): ");
        String action = in.nextLine().trim().toLowerCase();

        switch (action) {
            case "a":
                printRuns(dao.findAll());
                break;
            case "b":
                System.out.print("Enter job name: ");
                String name = in.nextLine().trim();
                printRuns(dao.findByJobName(name));
                break;
            case "c":
                resumeRunFlow();
                break;
            case "d":
                System.out.print("Enter Run ID to delete: ");
                String delId = in.nextLine().trim();
                boolean deleted = dao.deleteById(delId);
                System.out.println(deleted ? "Deleted " + delId : "Run not found: " + delId);
                break;
            default:
                System.out.println("Unknown action.");
        }
    }

    private void resumeRunFlow()
            throws IOException, InvalidJobException, InterruptedException {
        System.out.print("Enter Run ID to resume (e.g., RUN-1): ");
        String id = in.nextLine().trim();
        JobRun run = dao.findById(id);
        if (run == null) {
            System.out.println("Run not found: " + id);
            return;
        }
        if (run.getStatus() == JobRun.Status.SUCCEEDED) {
            System.out.println("Run " + id + " already SUCCEEDED; nothing to resume.");
            return;
        }
        Job job = resolveJob(run);
        if (job == null) {
            System.out.println("Could not resolve job blueprint for " + run.getJobName());
            return;
        }
        JobRun resumed = engine.resume(run, job);
        System.out.println(plainFormatter.format(resumed));
    }

    private Job resolveJob(JobRun run) throws IOException, InvalidJobException {
        if (run.getJob() != null) {
            return run.getJob();
        }
        String jobName = run.getJobName();
        if ("cold-chain-pipeline".equals(jobName)) {
            return SampleJobs.coldChainPipeline();
        }
        if ("flaky-pipeline".equals(jobName)) {
            return SampleJobs.flakyPipeline();
        }
        if ("hanging-pipeline".equals(jobName)) {
            return SampleJobs.hangingPipeline();
        }
        System.out.print("Enter CSV path for '" + jobName + "' [data/sample_pipeline.csv]: ");
        String path = in.nextLine().trim();
        if (path.isEmpty()) {
            path = "data/sample_pipeline.csv";
        }
        return csvLoader.load(path);
    }

    private void viewAndExportReport() throws IOException {
        System.out.print("Enter Run ID (or 'all' to export history): ");
        String id = in.nextLine().trim();
        if ("all".equalsIgnoreCase(id)) {
            List<JobRun> all = dao.findAll();
            if (all.isEmpty()) {
                System.out.println("No runs recorded yet.");
                return;
            }
            String outPath = "reports/all_runs.csv";
            csvExporter.exportAllRuns(all, outPath);
            System.out.println("Exported all runs to " + outPath);
            return;
        }

        JobRun run = dao.findById(id);
        if (run == null) {
            System.out.println("Run not found: " + id);
            return;
        }
        System.out.println(plainFormatter.format(run));
        System.out.print("Export this run to CSV? (y/n): ");
        String ans = in.nextLine().trim();
        if ("y".equalsIgnoreCase(ans)) {
            String outPath = "reports/" + run.getRunId() + ".csv";
            csvExporter.exportRun(run, outPath);
            System.out.println("Exported to " + outPath);
        }
    }

    private void viewStreamAnalytics() {
        List<JobRun> all = dao.findAll();
        if (all.isEmpty()) {
            System.out.println("No runs recorded yet.");
            return;
        }
        System.out.println(streamFormatter.formatHistoryDashboard(all));
        System.out.print("Filter only FAILED/PARTIALLY_FAILED runs? (y/n): ");
        if ("y".equalsIgnoreCase(in.nextLine().trim())) {
            List<JobRun> problems = streamFormatter.filterRuns(all,
                    r -> r.getStatus() == JobRun.Status.FAILED
                            || r.getStatus() == JobRun.Status.PARTIALLY_FAILED);
            printRuns(problems);
        }
        System.out.print("Enter Run ID for per-run Stream report (or blank to skip): ");
        String id = in.nextLine().trim();
        if (!id.isEmpty()) {
            JobRun run = dao.findById(id);
            if (run == null) {
                System.out.println("Run not found: " + id);
            } else {
                System.out.println(streamFormatter.format(run));
            }
        }
    }

    private void showDbMetadata() {
        if (!mysqlOnline) {
            System.out.println("DB Metadata skipped (OFFLINE FALLBACK mode).");
            return;
        }
        DBConnection.printDatabaseInfo();
        if (dao instanceof JdbcRunDAO) {
            ((JdbcRunDAO) dao).printSchemaMetadata();
        }
    }

    private void printRuns(List<JobRun> runs) {
        if (runs.isEmpty()) {
            System.out.println("No matching runs found.");
            return;
        }
        for (JobRun r : runs) {
            System.out.println(r.getRunId() + " | " + r.getJobName() + " | " + r.getStatus());
        }
    }

    private int readInt(String prompt) {
        while (true) {
            System.out.print(prompt);
            try {
                return Integer.parseInt(in.nextLine().trim());
            } catch (NumberFormatException e) {
                System.out.println("Please type a number.");
            }
        }
    }
}
