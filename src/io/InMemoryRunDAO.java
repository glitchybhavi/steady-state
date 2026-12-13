package io;

import core.JobRun;
import core.RunDAO;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CLASS: InMemoryRunDAO
 * SYLLABUS TOPIC: Unit 2, 3 & 4 - Synchronized LinkedHashMap Repository
 * WHAT IS THIS CLASS?: In-memory implementation of RunDAO supporting full CRUD
 * for offline fallback and automated testing.
 */
public class InMemoryRunDAO implements RunDAO {
    private final Map<String, JobRun> runs = new LinkedHashMap<>();

    @Override
    public synchronized void save(JobRun run) {
        runs.put(run.getRunId(), run);
    }

    @Override
    public synchronized JobRun findById(String runId) {
        return runs.get(runId);
    }

    @Override
    public synchronized List<JobRun> findAll() {
        return new ArrayList<>(runs.values());
    }

    @Override
    public synchronized boolean deleteById(String runId) {
        return runs.remove(runId) != null;
    }

    @Override
    public synchronized List<JobRun> findByJobName(String jobName) {
        List<JobRun> matches = new ArrayList<>();
        if (jobName == null) {
            return matches;
        }
        for (JobRun run : runs.values()) {
            if (jobName.equalsIgnoreCase(run.getJobName())) {
                matches.add(run);
            }
        }
        return matches;
    }
}
