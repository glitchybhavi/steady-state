package app;

import core.JobRun;
import core.StepRun;

/**
 * CLASS: PlainTextReportFormatter
 * SYLLABUS TOPIC: Unit 1 - StringBuilder Report Formatting & Aggregation
 * WHAT IS THIS CLASS?: Summarizes a JobRun and renders an aligned console table.
 */
public class PlainTextReportFormatter implements ReportFormatter {
    private static class Summary {
        final int succeeded;
        final int failed;
        final int skipped;
        final int totalAttempts;
        final long durationMillis;

        Summary(int succeeded, int failed, int skipped,
                int totalAttempts, long durationMillis) {
            this.succeeded = succeeded;
            this.failed = failed;
            this.skipped = skipped;
            this.totalAttempts = totalAttempts;
            this.durationMillis = durationMillis;
        }
    }

    @Override
    public String format(JobRun run) {
        Summary summary = summarize(run);
        StringBuilder sb = new StringBuilder();
        sb.append("==== REPORT: ").append(run.getJobName())
                .append(" (").append(run.getRunId()).append(") ====\n");
        sb.append(padRight("STEP", 20))
                .append(padRight("STATUS", 12))
                .append(padRight("ATTEMPTS", 10))
                .append("LAST ERROR\n");
        for (StepRun stepRun : run.getStepRuns()) {
            String error = (stepRun.getLastError() == null)
                    ? "-" : stepRun.getLastError();
            sb.append(padRight(stepRun.getStepId(), 20))
                    .append(padRight(stepRun.getStatus().toString(), 12))
                    .append(padRight(String.valueOf(stepRun.getAttempts()), 10))
                    .append(error).append("\n");
        }
        sb.append("Result: ").append(run.getStatus())
                .append(" | succeeded ").append(summary.succeeded)
                .append(", failed ").append(summary.failed)
                .append(", skipped ").append(summary.skipped)
                .append(" | attempts ").append(summary.totalAttempts)
                .append(" | ").append(summary.durationMillis).append(" ms");
        return sb.toString();
    }

    private Summary summarize(JobRun run) {
        int ok = 0;
        int bad = 0;
        int skip = 0;
        int attempts = 0;
        for (StepRun stepRun : run.getStepRuns()) {
            attempts += stepRun.getAttempts();
            switch (stepRun.getStatus()) {
                case SUCCEEDED:
                    ok++;
                    break;
                case FAILED:
                    bad++;
                    break;
                case SKIPPED:
                    skip++;
                    break;
                default:
                    break;
            }
        }
        long duration = (run.getEndedAt() >= run.getStartedAt() && run.getStartedAt() > 0L)
                ? (run.getEndedAt() - run.getStartedAt()) : 0L;
        return new Summary(ok, bad, skip, attempts, duration);
    }

    private String padRight(String text, int width) {
        StringBuilder sb = new StringBuilder(text);
        while (sb.length() < width) {
            sb.append(' ');
        }
        return sb.toString();
    }
}
