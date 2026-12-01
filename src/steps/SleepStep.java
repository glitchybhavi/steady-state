package steps;

/**
 * CLASS: SleepStep
 * SYLLABUS TOPIC: Unit 1 & 3 Inheritance, Thread.sleep() & Interruption
 * WHAT IS THIS CLASS?: Simulates pipeline I/O or slow work by sleeping for
 * workMillis; exits early with InterruptedException if cancelled on timeout.
 */
public class SleepStep extends AbstractStep {

    private final long workMillis;

    public SleepStep(String name, long workMillis) {
        super(name);
        this.workMillis = workMillis;
    }

    @Override
    protected String doWork() throws InterruptedException {
        Thread.sleep(workMillis);
        return getName() + " completed";
    }
}
