package core;

import java.util.List;

/**
 * INTERFACE: RunDAO
 * SYLLABUS TOPIC: Unit 1 & 4 - Data Access Object Contract
 * WHAT IS THIS CLASS?: Abstracts JobRun storage so Phase 2 can plug in MySQL JDBC.
 */
public interface RunDAO {
    void save(JobRun run);

    JobRun findById(String runId);

    List<JobRun> findAll();
}
