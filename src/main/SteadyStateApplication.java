package main;

import app.ConsoleMenu;
import app.ConsoleRunListener;
import app.PlainTextReportFormatter;
import core.RunDAO;
import engine.JobEngine;
import io.InMemoryRunDAO;
import steps.FailurePolicy;
import steps.RetryPolicy;
import steps.SchedulingStrategy;

/**
 * CLASS: SteadyStateApplication
 * WHAT IS THIS CLASS?: Wires concrete storage, policies, observer, and report
 * formatter into JobEngine and launches ConsoleMenu.
 */
public class SteadyStateApplication {
    public static void main(String[] args) {
        RunDAO dao = new InMemoryRunDAO();
        JobEngine engine = new JobEngine(
                3,
                new RetryPolicy.FixedDelay(500L),
                new FailurePolicy.SkipDependents(),
                new SchedulingStrategy.Alphabetical(),
                dao);
        engine.addListener(new ConsoleRunListener());
        new ConsoleMenu(engine, dao, new PlainTextReportFormatter()).start();
    }
}
