package core;

/**
 * INTERFACE: Step
 * SYLLABUS TOPIC: Unit 1 - Interfaces & Runtime Polymorphism
 * WHAT IS THIS CLASS?: Pure contract for any executable unit of work in a job.
 */
public interface Step {
    String getName();

    String execute() throws Exception;
}
