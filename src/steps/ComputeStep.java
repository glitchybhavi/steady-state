package steps;

/**
 * CLASS: ComputeStep
 * SYLLABUS TOPIC: Unit 1 Concrete Subclass Performing CPU Calculation
 * WHAT IS THIS CLASS?: Computes n! (factorial) to simulate CPU-bound step work.
 */
public class ComputeStep extends AbstractStep {

    private final int n;

    public ComputeStep(String name, int n) {
        super(name);
        this.n = n;
    }

    @Override
    protected String doWork() {
        long factorial = 1L;
        for (int i = 2; i <= n; i++) {
            factorial = factorial * i;
        }
        return "factorial(" + n + ") = " + factorial;
    }
}
