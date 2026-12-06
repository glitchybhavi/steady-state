package core;

import java.util.List;

/**
 * INTERFACE: RunDAO
 * SYLLABUS TOPIC: Unit 1, 4 & 5 - Data Access Object & Generic Repository
 * WHAT IS THIS CLASS?: Run persistence contract extending generic Repository<JobRun>
 * with job-name filtering so both InMemoryRunDAO and JdbcRunDAO share one API.
 */
public interface RunDAO extends Repository<JobRun> {
    List<JobRun> findByJobName(String jobName);
}
