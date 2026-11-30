package app;

import core.RunEvent;
import core.RunListener;

/**
 * CLASS: ConsoleRunListener
 * SYLLABUS TOPIC: Unit 1 & 3 Synchronized Observer & StringBuilder Formatting
 * WHAT IS THIS CLASS?: Prints timestamped lifecycle events cleanly across worker
 * threads, resetting the elapsed timer at the start of every new run.
 */
public class ConsoleRunListener implements RunListener {
    private long firstEventTime = -1L;

    @Override
    public synchronized void onEvent(RunEvent e) {
        if (firstEventTime < 0 || e.getType() == RunEvent.Type.RUN_STARTED) {
            firstEventTime = e.getTimeMillis();
        }
        long elapsed = e.getTimeMillis() - firstEventTime;
        StringBuilder line = new StringBuilder();
        line.append("[+").append(padLeft(String.valueOf(elapsed), 5)).append("ms] ");
        line.append(padRight(e.getType().toString(), 22));
        line.append(padRight(e.getStepId(), 19));
        line.append(e.getMessage());
        System.out.println(line.toString());
    }

    private String padRight(String text, int width) {
        StringBuilder sb = new StringBuilder(text);
        while (sb.length() < width) {
            sb.append(' ');
        }
        return sb.toString();
    }

    private String padLeft(String text, int width) {
        StringBuilder sb = new StringBuilder();
        while (sb.length() + text.length() < width) {
            sb.append(' ');
        }
        sb.append(text);
        return sb.toString();
    }
}
