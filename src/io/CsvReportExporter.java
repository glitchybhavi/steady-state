package io;

import core.JobRun;
import core.StepRun;
import core.StepStatus;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileWriter;
import java.io.IOException;
import java.util.List;

/**
 * CLASS: CsvReportExporter
 * SYLLABUS TOPIC: Unit 5 - BufferedWriter File Handling & CSV Formatting
 * WHAT IS THIS CLASS?: Exports single-run step details and multi-run execution
 * summaries to CSV files with RFC-4180 field escaping.
 */
public class CsvReportExporter {

    public void exportRun(JobRun run, String outputPath) throws IOException {
        if (run == null) {
            throw new IllegalArgumentException("run cannot be null");
        }
        File outFile = prepareOutputFile(outputPath);

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(outFile))) {
            writer.write("run_id,job_name,run_status,step_id,step_status,attempts,started_at,ended_at,duration_ms,last_error");
            writer.newLine();

            String runId = escapeCsv(run.getRunId());
            String jobName = escapeCsv(run.getJobName());
            String runStatus = escapeCsv(run.getStatus().name());

            for (StepRun sr : run.getStepRuns()) {
                long durationMs = safeDuration(sr.getStartedAt(), sr.getEndedAt());
                String line = runId
                        + "," + jobName
                        + "," + runStatus
                        + "," + escapeCsv(sr.getStepId())
                        + "," + escapeCsv(sr.getStatus().name())
                        + "," + sr.getAttempts()
                        + "," + sr.getStartedAt()
                        + "," + sr.getEndedAt()
                        + "," + durationMs
                        + "," + escapeCsv(sr.getLastError());
                writer.write(line);
                writer.newLine();
            }
        }
    }

    public void exportAllRuns(List<JobRun> runs, String outputPath) throws IOException {
        File outFile = prepareOutputFile(outputPath);

        try (BufferedWriter writer = new BufferedWriter(new FileWriter(outFile))) {
            writer.write("run_id,job_name,status,total_steps,succeeded,failed,skipped,started_at,ended_at,duration_ms");
            writer.newLine();

            if (runs == null) {
                return;
            }
            for (JobRun run : runs) {
                List<StepRun> stepRuns = run.getStepRuns();
                int succeeded = 0;
                int failed = 0;
                int skipped = 0;
                for (StepRun sr : stepRuns) {
                    StepStatus status = sr.getStatus();
                    if (status == StepStatus.SUCCEEDED) {
                        succeeded++;
                    } else if (status == StepStatus.FAILED) {
                        failed++;
                    } else if (status == StepStatus.SKIPPED) {
                        skipped++;
                    }
                }
                long durationMs = safeDuration(run.getStartedAt(), run.getEndedAt());
                String line = escapeCsv(run.getRunId())
                        + "," + escapeCsv(run.getJobName())
                        + "," + escapeCsv(run.getStatus().name())
                        + "," + stepRuns.size()
                        + "," + succeeded
                        + "," + failed
                        + "," + skipped
                        + "," + run.getStartedAt()
                        + "," + run.getEndedAt()
                        + "," + durationMs;
                writer.write(line);
                writer.newLine();
            }
        }
    }

    private File prepareOutputFile(String outputPath) throws IOException {
        if (outputPath == null || outputPath.trim().isEmpty()) {
            throw new IllegalArgumentException("outputPath cannot be empty");
        }
        File outFile = new File(outputPath.trim());
        File parent = outFile.getParentFile();
        if (parent != null && !parent.exists() && !parent.mkdirs()) {
            throw new IOException("Could not create parent directory: " + parent.getPath());
        }
        return outFile;
    }

    private long safeDuration(long startedAt, long endedAt) {
        return (endedAt >= startedAt && startedAt > 0L) ? (endedAt - startedAt) : 0L;
    }

    private String escapeCsv(String value) {
        if (value == null) {
            return "";
        }
        boolean needsQuotes = value.contains(",") || value.contains("\"")
                || value.contains("\n") || value.contains("\r");
        if (!needsQuotes) {
            return value;
        }
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }
}
