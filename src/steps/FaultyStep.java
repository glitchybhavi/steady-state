package steps;

import core.SteadyStateException.StepExecutionException;

/**
 * CLASS: FaultyStep
 * SYLLABUS TOPIC: Unit 1 Polymorphic Fault Injection
 * WHAT IS THIS CLASS?: Fails with a chosen probability using Math.random()
 * to exercise retry recovery in JobEngine.
 */
public class FaultyStep extends AbstractStep {

    private final double failureChance;

    public FaultyStep(String name, double failureChance) {
        super(name);
        this.failureChance = failureChance;
    }

    @Override
    protected String doWork() throws StepExecutionException {
        if (Math.random() < failureChance) {
            throw new StepExecutionException(getName() + " failed randomly");
        }
        return getName() + " succeeded";
    }
}
