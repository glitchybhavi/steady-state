package steps;

import core.Step;

/**
 * CLASS: AbstractStep
 * SYLLABUS TOPIC: Unit 1 Abstract Class & Template Method Pattern
 * WHAT IS THIS CLASS?: Measures execution duration around doWork() and appends
 * elapsed milliseconds to the returned output message.
 */
public abstract class AbstractStep implements Step {

    private final String name;

    protected AbstractStep(String name) {
        this.name = name;
    }

    @Override
    public String getName() {
        return name;
    }

    @Override
    public final String execute() throws Exception {
        long start = System.currentTimeMillis();
        String message = doWork();
        long elapsed = System.currentTimeMillis() - start;
        return message + " (" + elapsed + " ms)";
    }

    protected abstract String doWork() throws Exception;
}
