package app;

import core.JobRun;

/**
 * INTERFACE: ReportFormatter
 * SYLLABUS TOPIC: Unit 1 & 5 Report Formatting Strategy Interface
 * WHAT IS THIS CLASS?: Formats a completed JobRun into a readable text report.
 */
public interface ReportFormatter {
    String format(JobRun run);
}
