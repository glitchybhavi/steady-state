package engine;

import core.StepDefinition;
import steps.SchedulingStrategy;
import java.util.PriorityQueue;

/**
 * CLASS: ReadyQueue
 * SYLLABUS TOPIC: Unit 2 & 3 PriorityQueue & Producer-Consumer (wait/notifyAll)
 * WHAT IS THIS CLASS?: Thread-safe priority queue that orders ready steps using
 * SchedulingStrategy and puts idle worker threads into WAITING until work arrives
 * or close() is called.
 */
public class ReadyQueue {
    private final PriorityQueue<StepDefinition> queue;
    private boolean closed = false;

    public ReadyQueue(SchedulingStrategy strategy) {
        this.queue = new PriorityQueue<>(11, strategy);
    }

    public synchronized void put(StepDefinition step) {
        if (closed || step == null) {
            return;
        }
        queue.add(step);
        notifyAll();
    }

    public synchronized StepDefinition take() throws InterruptedException {
        while (queue.isEmpty() && !closed) {
            wait();
        }
        return queue.poll();
    }

    public synchronized void close() {
        closed = true;
        notifyAll();
    }
}
