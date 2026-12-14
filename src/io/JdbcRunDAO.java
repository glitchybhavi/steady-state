package io;

import core.JobRun;
import core.RunDAO;
import core.StepRun;
import core.StepStatus;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.ResultSetMetaData;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;

/**
 * CLASS: JdbcRunDAO
 * SYLLABUS TOPIC: Unit 4 - JDBC CRUD, PreparedStatement, Transactions & ResultSetMetaData
 * WHAT IS THIS CLASS?: Thread-safe MySQL DAO implementing core.RunDAO with atomic
 * save() transactions, rollback on SQLException, and schema metadata inspection.
 */
public class JdbcRunDAO implements RunDAO {
    private static final int MAX_ERROR_LENGTH = 500;

    @Override
    public synchronized void save(JobRun run) {
        String upsertJobRun =
                "INSERT INTO job_runs (run_id, job_name, status, started_at, ended_at) "
                + "VALUES (?, ?, ?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE "
                + "job_name = VALUES(job_name), status = VALUES(status), "
                + "started_at = VALUES(started_at), ended_at = VALUES(ended_at)";

        String upsertStepRun =
                "INSERT INTO step_runs (run_id, step_id, status, attempts, started_at, ended_at, last_error) "
                + "VALUES (?, ?, ?, ?, ?, ?, ?) "
                + "ON DUPLICATE KEY UPDATE "
                + "status = VALUES(status), attempts = VALUES(attempts), "
                + "started_at = VALUES(started_at), ended_at = VALUES(ended_at), "
                + "last_error = VALUES(last_error)";

        try (Connection con = DBConnection.getConnection()) {
            con.setAutoCommit(false);
            try (PreparedStatement psJob = con.prepareStatement(upsertJobRun);
                 PreparedStatement psStep = con.prepareStatement(upsertStepRun)) {

                psJob.setString(1, run.getRunId());
                psJob.setString(2, run.getJobName());
                psJob.setString(3, run.getStatus().toString());
                psJob.setLong(4, run.getStartedAt());
                psJob.setLong(5, run.getEndedAt());
                psJob.executeUpdate();

                for (StepRun sr : run.getStepRuns()) {
                    psStep.setString(1, run.getRunId());
                    psStep.setString(2, sr.getStepId());
                    psStep.setString(3, sr.getStatus().toString());
                    psStep.setInt(4, sr.getAttempts());
                    psStep.setLong(5, sr.getStartedAt());
                    psStep.setLong(6, sr.getEndedAt());
                    psStep.setString(7, truncateError(sr.getLastError()));
                    psStep.executeUpdate();
                }

                con.commit();
            } catch (SQLException inner) {
                rollbackQuietly(con);
                logSqlError("save(" + run.getRunId() + ")", inner);
            }
        } catch (SQLException outer) {
            logSqlError("save connection(" + run.getRunId() + ")", outer);
        }
    }

    @Override
    public synchronized JobRun findById(String runId) {
        String sql = "SELECT run_id, job_name, status, started_at, ended_at "
                + "FROM job_runs WHERE run_id = ?";
        try (Connection con = DBConnection.getConnection();
             PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    return mapJobRun(con, rs);
                }
            }
        } catch (SQLException e) {
            logSqlError("findById(" + runId + ")", e);
        }
        return null;
    }

    @Override
    public synchronized List<JobRun> findAll() {
        List<JobRun> runs = new ArrayList<>();
        String sql = "SELECT run_id, job_name, status, started_at, ended_at "
                + "FROM job_runs ORDER BY started_at ASC, run_id ASC";
        try (Connection con = DBConnection.getConnection();
             PreparedStatement ps = con.prepareStatement(sql);
             ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                runs.add(mapJobRun(con, rs));
            }
        } catch (SQLException e) {
            logSqlError("findAll()", e);
        }
        return runs;
    }

    @Override
    public synchronized List<JobRun> findByJobName(String jobName) {
        List<JobRun> runs = new ArrayList<>();
        String sql = "SELECT run_id, job_name, status, started_at, ended_at "
                + "FROM job_runs WHERE job_name = ? ORDER BY started_at ASC, run_id ASC";
        try (Connection con = DBConnection.getConnection();
             PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, jobName);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    runs.add(mapJobRun(con, rs));
                }
            }
        } catch (SQLException e) {
            logSqlError("findByJobName(" + jobName + ")", e);
        }
        return runs;
    }

    @Override
    public synchronized boolean deleteById(String runId) {
        String sql = "DELETE FROM job_runs WHERE run_id = ?";
        try (Connection con = DBConnection.getConnection();
             PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, runId);
            return ps.executeUpdate() > 0;
        } catch (SQLException e) {
            logSqlError("deleteById(" + runId + ")", e);
            return false;
        }
    }

    public synchronized void syncRunIdCounter() {
        String sql = "SELECT run_id FROM job_runs";
        int max = 0;
        try (Connection con = DBConnection.getConnection();
             Statement st = con.createStatement();
             ResultSet rs = st.executeQuery(sql)) {
            while (rs.next()) {
                String id = rs.getString("run_id");
                if (id != null && id.startsWith("RUN-")) {
                    try {
                        int n = Integer.parseInt(id.substring(4));
                        if (n > max) {
                            max = n;
                        }
                    } catch (NumberFormatException ignored) {
                        // Ignore custom run IDs such as RUN-CRASH-1.
                    }
                }
            }
            JobRun.syncCounter(max);
        } catch (SQLException e) {
            logSqlError("syncRunIdCounter()", e);
        }
    }

    public void printSchemaMetadata() {
        String[] queries = {
                "SELECT run_id, job_name, status, started_at, ended_at FROM job_runs LIMIT 1",
                "SELECT run_id, step_id, status, attempts, started_at, ended_at, last_error FROM step_runs LIMIT 1"
        };
        String[] labels = { "job_runs", "step_runs" };

        try (Connection con = DBConnection.getConnection();
             Statement st = con.createStatement()) {
            for (int q = 0; q < queries.length; q++) {
                try (ResultSet rs = st.executeQuery(queries[q])) {
                    ResultSetMetaData rsmd = rs.getMetaData();
                    System.out.println("=== ResultSetMetaData: " + labels[q] + " ===");
                    int cols = rsmd.getColumnCount();
                    for (int i = 1; i <= cols; i++) {
                        System.out.println("  col " + i + ": "
                                + rsmd.getColumnName(i) + " (" + rsmd.getColumnTypeName(i) + ")");
                    }
                }
            }
        } catch (SQLException e) {
            logSqlError("printSchemaMetadata()", e);
        }
    }

    private JobRun mapJobRun(Connection con, ResultSet rs) throws SQLException {
        String runId = rs.getString("run_id");
        String jobName = rs.getString("job_name");
        JobRun.Status status = JobRun.Status.valueOf(rs.getString("status"));
        long startedAt = rs.getLong("started_at");
        long endedAt = rs.getLong("ended_at");
        List<StepRun> steps = loadSteps(con, runId);
        return JobRun.fromDatabase(runId, jobName, status, startedAt, endedAt, steps);
    }

    private List<StepRun> loadSteps(Connection con, String runId) throws SQLException {
        List<StepRun> list = new ArrayList<>();
        String sql = "SELECT step_id, status, attempts, started_at, ended_at, last_error "
                + "FROM step_runs WHERE run_id = ? ORDER BY started_at ASC, step_id ASC";
        try (PreparedStatement ps = con.prepareStatement(sql)) {
            ps.setString(1, runId);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    list.add(StepRun.fromDatabase(
                            rs.getString("step_id"),
                            StepStatus.valueOf(rs.getString("status")),
                            rs.getInt("attempts"),
                            rs.getLong("started_at"),
                            rs.getLong("ended_at"),
                            rs.getString("last_error")));
                }
            }
        }
        return list;
    }

    private String truncateError(String error) {
        if (error == null || error.length() <= MAX_ERROR_LENGTH) {
            return error;
        }
        return error.substring(0, MAX_ERROR_LENGTH);
    }

    private void rollbackQuietly(Connection con) {
        try {
            con.rollback();
        } catch (SQLException e) {
            logSqlError("rollback", e);
        }
    }

    private void logSqlError(String context, SQLException e) {
        System.err.println("JDBC error in " + context
                + " | SQLState=" + e.getSQLState()
                + ", ErrorCode=" + e.getErrorCode()
                + ", Message=" + e.getMessage());
    }
}
