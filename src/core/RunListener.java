package core;

/**
 * INTERFACE: RunListener
 * SYLLABUS TOPIC: Unit 1 - Observer Interface
 * WHAT IS THIS CLASS?: Receives real-time lifecycle events emitted by JobEngine.
 */
public interface RunListener {
    void onEvent(RunEvent event);
}
