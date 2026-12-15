package app;

import core.JobRun;
import core.StepRun;
import core.StepStatus;
import java.util.List;
import java.util.function.Predicate;
import java.util.stream.Collectors;

/**
 * CLASS: StreamAnalyticsFormatter
 * SYLLABUS TOPIC: Unit 5 - Lambdas, Method References (::) & Stream API
 * WHAT IS THIS CLASS?: Renders per-run and cross-run analytics using filter, map,
 * sorted, distinct, limit, count, reduce, Collectors.toList(), and Predicate<JobRun>.
 */
public class StreamAnalyticsFormatter implements ReportFormatter {
    @Override
    public String format(JobRun run) {
        List<StepRun> steps = run.getStepRuns();

        long succeeded = steps.stream()
                .filter(sr -> sr.getStatus() == StepStatus.SUCCEEDED)
                .count();
        long failed = steps.stream()
                .filter(sr -> sr.getStatus() == StepStatus.FAILED)
                .count();
        long skipped = steps.stream()
                .filter(sr -> sr.getStatus() == StepStatus.SKIPPED)
                .count();
        int totalAttempts = steps.stream()
                .map(StepRun::getAttempts)
                .reduce(0, Integer::sum);

        List<String> failedIds = steps.stream()
                .filter(sr -> sr.getStatus() == StepStatus.FAILED)
                .map(StepRun::getStepId)
                .collect(Collectors.toList());

        List<StepRun> slowestSteps = steps.stream()
                .filter(sr -> sr.getStartedAt() > 0L && sr.getEndedAt() >= sr.getStartedAt())
                .sorted((a, b) -> Long.compare(durationOf(b), durationOf(a)))
                .limit(3)
                .collect(Collectors.toList());

        StringBuilder sb = new StringBuilder();
        sb.append("==== STREAM ANALYTICS: ").append(run.getJobName())
                .append(" (").append(run.getRunId()).append(") ====\n");
        sb.append("Status: ").append(run.getStatus())
                .append(" | Succeeded: ").append(succeeded)
                .append(" | Failed: ").append(failed)
                .append(" | Skipped: ").append(skipped)
                .append(" | Total Attempts: ").append(totalAttempts).append("\n");
        sb.append("Failed Steps: ").append(failedIds.isEmpty() ? "none" : failedIds).append("\n");
        sb.append("Top 3 Slowest Steps:\n");
        if (slowestSteps.isEmpty()) {
            sb.append("  (none recorded)\n");
        } else {
            for (StepRun sr : slowestSteps) {
                sb.append("  - ").append(sr.getStepId())
                        .append(": ").append(durationOf(sr)).append(" ms (")
                        .append(sr.getStatus()).append(")\n");
            }
        }
        return sb.toString();
    }

    public String formatHistoryDashboard(List<JobRun> runs) {
        long total = runs.size();
        long passed = runs.stream()
                .filter(r -> r.getStatus() == JobRun.Status.SUCCEEDED)
                .count();
        long problemRuns = runs.stream()
                .filter(r -> r.getStatus() == JobRun.Status.FAILED
                        || r.getStatus() == JobRun.Status.PARTIALLY_FAILED)
                .count();

        List<String> distinctJobs = runs.stream()
                .map(JobRun::getJobName)
                .distinct()
                .collect(Collectors.toList());

        List<JobRun> slowestRuns = runs.stream()
                .filter(r -> r.getStartedAt() > 0L && r.getEndedAt() >= r.getStartedAt())
                .sorted((a, b) -> Long.compare(runDurationOf(b), runDurationOf(a)))
                .limit(3)
                .collect(Collectors.toList());

        StringBuilder sb = new StringBuilder();
        sb.append("==== RUN HISTORY STREAM DASHBOARD ====\n");
        sb.append("Total Runs: ").append(total)
                .append(" | Succeeded: ").append(passed)
                .append(" | Failed/Partial: ").append(problemRuns).append("\n");
        sb.append("Distinct Pipelines: ").append(distinctJobs).append("\n");
        sb.append("Top 3 Slowest Runs:\n");
        if (slowestRuns.isEmpty()) {
            sb.append("  (none recorded)\n");
        } else {
            for (JobRun r : slowestRuns) {
                sb.append("  - ").append(r.getRunId())
                        .append(" (").append(r.getJobName()).append("): ")
                        .append(runDurationOf(r)).append(" ms [")
                        .append(r.getStatus()).append("]\n");
            }
        }
        return sb.toString();
    }

    public List<JobRun> filterRuns(List<JobRun> runs, Predicate<JobRun> condition) {
        return runs.stream().filter(condition).collect(Collectors.toList());
    }

    private static long durationOf(StepRun sr) {
        return Math.max(0L, sr.getEndedAt() - sr.getStartedAt());
    }

    private static long runDurationOf(JobRun run) {
        return Math.max(0L, run.getEndedAt() - run.getStartedAt());
    }
}
