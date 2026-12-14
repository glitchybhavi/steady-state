package main;

import app.ConsoleMenu;
import app.ConsoleRunListener;
import app.PlainTextReportFormatter;
import app.StreamAnalyticsFormatter;
import core.RunDAO;
import engine.JobEngine;
import io.CsvJobLoader;
import io.CsvReportExporter;
import io.DBConnection;
import io.InMemoryRunDAO;
import io.JdbcRunDAO;
import java.sql.SQLException;
import steps.FailurePolicy;
import steps.RetryPolicy;
import steps.SchedulingStrategy;

/**
 * CLASS: SteadyStateApplication
 * SYLLABUS TOPIC: Unit 4 & 6 - Main Composition Root & Dual-Persistence Fallback
 * WHAT IS THIS CLASS?: Auto-selects MySQL JdbcRunDAO or InMemoryRunDAO fallback,
 * wires formatters/CSV tools/listeners into JobEngine, and starts ConsoleMenu.
 */
public class SteadyStateApplication {
    public static void main(String[] args) {
        RunDAO dao;
        boolean mysqlOnline = false;

        if (DBConnection.isConfigured()) {
            try {
                DBConnection.initSchema();
                JdbcRunDAO jdbcDao = new JdbcRunDAO();
                jdbcDao.syncRunIdCounter();
                dao = jdbcDao;
                mysqlOnline = true;
                System.out.println("Connected to MySQL (JdbcRunDAO active)");
            } catch (SQLException e) {
                System.out.println("MySQL initialization failed (" + e.getMessage()
                        + ") - falling back to InMemoryRunDAO.");
                dao = new InMemoryRunDAO();
            }
        } else {
            System.out.println("MySQL not configured/reachable - using InMemoryRunDAO fallback.");
            dao = new InMemoryRunDAO();
        }

        JobEngine engine = new JobEngine(
                3,
                new RetryPolicy.FixedDelay(500L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                dao);
        engine.addListener(new ConsoleRunListener());

        new ConsoleMenu(
                engine,
                dao,
                new PlainTextReportFormatter(),
                new StreamAnalyticsFormatter(),
                new CsvJobLoader(),
                new CsvReportExporter(),
                mysqlOnline).start();
    }
}
