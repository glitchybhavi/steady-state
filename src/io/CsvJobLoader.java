package io;

import core.DependencyGraph;
import core.Job;
import core.SteadyStateException.InvalidJobException;
import core.Step;
import core.StepDefinition;
import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import steps.ComputeStep;
import steps.FaultyStep;
import steps.SleepStep;

/**
 * CLASS: CsvJobLoader
 * SYLLABUS TOPIC: Unit 5 - BufferedReader File Handling, Parsing & Collections Integration
 * WHAT IS THIS CLASS?: Reads a CSV pipeline definition file, validates rows into typed
 * StepDefinitions inside a Job, and verifies the resulting DAG with DependencyGraph.
 */
public class CsvJobLoader {

    public Job load(String filePath) throws IOException, InvalidJobException {
        if (filePath == null || filePath.trim().isEmpty()) {
            throw new InvalidJobException("CSV file path cannot be empty");
        }
        File file = new File(filePath.trim());
        Job job = new Job(deriveJobName(file));

        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            int lineNumber = 0;
            while ((line = reader.readLine()) != null) {
                lineNumber++;
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")
                        || trimmed.equalsIgnoreCase("step_id,type,param,retries,timeout_sec,depends_on")) {
                    continue;
                }
                StepDefinition stepDef = parseRow(trimmed, lineNumber);
                job.addStep(stepDef);
            }
        }

        DependencyGraph.from(job);
        return job;
    }

    private StepDefinition parseRow(String row, int lineNumber) throws InvalidJobException {
        String[] cols = row.split(",", -1);
        if (cols.length != 6) {
            throw new InvalidJobException(
                    "Line " + lineNumber + ": expected 6 CSV columns, found " + cols.length);
        }

        String stepId = cols[0].trim();
        String type = cols[1].trim().toUpperCase();
        String param = cols[2].trim();
        String retriesText = cols[3].trim();
        String timeoutText = cols[4].trim();
        String dependsText = cols[5].trim();

        int maxRetries;
        int timeoutSeconds;
        try {
            maxRetries = Integer.parseInt(retriesText);
            timeoutSeconds = Integer.parseInt(timeoutText);
        } catch (NumberFormatException e) {
            throw new InvalidJobException(
                    "Line " + lineNumber + ": invalid retry/timeout integer - " + e.getMessage());
        }

        Step step = buildStep(stepId, type, param, lineNumber);
        List<String> dependsOn = parseDependencies(dependsText);

        try {
            return new StepDefinition(stepId, step, dependsOn, maxRetries, timeoutSeconds);
        } catch (IllegalArgumentException e) {
            throw new InvalidJobException("Line " + lineNumber + ": " + e.getMessage());
        }
    }

    private Step buildStep(String stepId, String type, String param, int lineNumber)
            throws InvalidJobException {
        try {
            switch (type) {
                case "SLEEP":
                    long millis = Long.parseLong(param);
                    if (millis < 0L) {
                        throw new InvalidJobException(
                                "Line " + lineNumber + ": SLEEP duration cannot be negative");
                    }
                    return new SleepStep(stepId, millis);
                case "COMPUTE":
                    int n = Integer.parseInt(param);
                    if (n < 0) {
                        throw new InvalidJobException(
                                "Line " + lineNumber + ": COMPUTE input cannot be negative");
                    }
                    return new ComputeStep(stepId, n);
                case "FAULTY":
                    double chance = Double.parseDouble(param);
                    if (chance < 0.0 || chance > 1.0) {
                        throw new InvalidJobException(
                                "Line " + lineNumber + ": FAULTY chance must be between 0.0 and 1.0");
                    }
                    return new FaultyStep(stepId, chance);
                default:
                    throw new InvalidJobException(
                            "Line " + lineNumber + ": unknown step type '" + type + "'");
            }
        } catch (NumberFormatException e) {
            throw new InvalidJobException(
                    "Line " + lineNumber + ": invalid step parameter '" + param + "'");
        }
    }

    private List<String> parseDependencies(String dependsText) {
        List<String> deps = new ArrayList<>();
        if (dependsText.isEmpty() || "-".equals(dependsText)) {
            return deps;
        }
        String[] parts = dependsText.split(";");
        for (String part : parts) {
            String dep = part.trim();
            if (!dep.isEmpty()) {
                deps.add(dep);
            }
        }
        return deps;
    }

    private String deriveJobName(File file) {
        String name = file.getName();
        if (name.toLowerCase().endsWith(".csv") && name.length() > 4) {
            return name.substring(0, name.length() - 4);
        }
        return name.isEmpty() ? "csv_job" : name;
    }
}
