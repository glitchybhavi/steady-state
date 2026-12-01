package steps;

import core.StepDefinition;
import java.util.Comparator;

/**
 * INTERFACE: SchedulingStrategy
 * SYLLABUS TOPIC: Unit 2 Custom Comparator Interface
 * WHAT IS THIS CLASS?: Orders ready steps inside ReadyQueue's PriorityQueue.
 */
public interface SchedulingStrategy extends Comparator<StepDefinition> {

    String getName();

    class Alphabetical implements SchedulingStrategy {
        @Override public int compare(StepDefinition a, StepDefinition b) {
            return a.getId().compareTo(b.getId());
        }

        @Override public String getName() { return "alphabetical"; }
    }

    class ShortestTimeoutFirst implements SchedulingStrategy {
        @Override public int compare(StepDefinition a, StepDefinition b) {
            int byTimeout = Integer.compare(a.getTimeoutSeconds(), b.getTimeoutSeconds());
            if (byTimeout != 0) {
                return byTimeout;
            }
            return a.getId().compareTo(b.getId());
        }

        @Override public String getName() { return "shortest-timeout-first"; }
    }
}
