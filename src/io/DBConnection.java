package io;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileReader;
import java.io.IOException;
import java.sql.Connection;
import java.sql.DatabaseMetaData;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

/**
 * CLASS: DBConnection
 * SYLLABUS TOPIC: Unit 4 & 6 - JDBC DriverManager, FileReader Config & DatabaseMetaData
 * WHAT IS THIS CLASS?: Reads config/database.properties via BufferedReader, tests
 * MySQL availability, creates tables if missing, and prints DatabaseMetaData.
 */
public class DBConnection {
    private static final String CONFIG_PATH = "config/database.properties";
    private static final String PLACEHOLDER_PASSWORD = "your_password_here";

    private static String[] loadConfig() {
        File file = new File(CONFIG_PATH);
        if (!file.exists() || !file.isFile()) {
            return null;
        }
        String url = "";
        String user = "";
        String password = "";
        try (BufferedReader reader = new BufferedReader(new FileReader(file))) {
            String line;
            while ((line = reader.readLine()) != null) {
                String trimmed = line.trim();
                if (trimmed.isEmpty() || trimmed.startsWith("#")) {
                    continue;
                }
                int eq = trimmed.indexOf('=');
                if (eq <= 0) {
                    continue;
                }
                String key = trimmed.substring(0, eq).trim();
                String val = trimmed.substring(eq + 1).trim();
                if ("db.url".equals(key)) {
                    url = val;
                } else if ("db.user".equals(key)) {
                    user = val;
                } else if ("db.password".equals(key)) {
                    password = val;
                }
            }
        } catch (IOException e) {
            return null;
        }
        if (url.isEmpty() || user.isEmpty() || PLACEHOLDER_PASSWORD.equals(password)) {
            return null;
        }
        return new String[] { url, user, password };
    }

    public static boolean isConfigured() {
        if (loadConfig() == null) {
            return false;
        }
        try (Connection con = getConnection()) {
            return con != null && !con.isClosed();
        } catch (SQLException e) {
            return false;
        }
    }

    public static Connection getConnection() throws SQLException {
        String[] cfg = loadConfig();
        if (cfg == null) {
            throw new SQLException("Missing or unconfigured " + CONFIG_PATH);
        }
        return DriverManager.getConnection(cfg[0], cfg[1], cfg[2]);
    }

    public static void initSchema() throws SQLException {
        String createJobRuns =
                "CREATE TABLE IF NOT EXISTS job_runs ("
                + "run_id VARCHAR(32) PRIMARY KEY, "
                + "job_name VARCHAR(100) NOT NULL, "
                + "status VARCHAR(20) NOT NULL, "
                + "started_at BIGINT, "
                + "ended_at BIGINT)";

        String createStepRuns =
                "CREATE TABLE IF NOT EXISTS step_runs ("
                + "run_id VARCHAR(32), "
                + "step_id VARCHAR(100), "
                + "status VARCHAR(20) NOT NULL, "
                + "attempts INT, "
                + "started_at BIGINT, "
                + "ended_at BIGINT, "
                + "last_error VARCHAR(500), "
                + "PRIMARY KEY (run_id, step_id), "
                + "FOREIGN KEY (run_id) REFERENCES job_runs(run_id) ON DELETE CASCADE)";

        try (Connection con = getConnection();
             Statement st = con.createStatement()) {
            st.executeUpdate(createJobRuns);
            st.executeUpdate(createStepRuns);
        }
    }

    public static void printDatabaseInfo() {
        try (Connection con = getConnection()) {
            DatabaseMetaData meta = con.getMetaData();
            System.out.println("=== JDBC DatabaseMetaData ===");
            System.out.println("Product: " + meta.getDatabaseProductName()
                    + " " + meta.getDatabaseProductVersion());
            System.out.println("Driver:  " + meta.getDriverName()
                    + " " + meta.getDriverVersion());
        } catch (SQLException e) {
            System.out.println("DatabaseMetaData unavailable: "
                    + "SQLState=" + e.getSQLState()
                    + ", ErrorCode=" + e.getErrorCode()
                    + ", Message=" + e.getMessage());
        }
    }
}
