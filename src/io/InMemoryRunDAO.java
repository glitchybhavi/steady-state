package io;

import core.JobRun;
import core.RunDAO;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * CLASS: InMemoryRunDAO
 * SYLLABUS TOPIC: Unit 2, 3 & 4 Synchronized LinkedHashMap Repository
 * WHAT IS THIS CLASS?: Phase 1 in-memory implementation of RunDAO; Phase 2 will
 * add JdbcRunDAO and CSV file persistence inside this same io package.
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
}
