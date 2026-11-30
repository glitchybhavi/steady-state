package core;

import core.SteadyStateException.CycleDetectedException;
import core.SteadyStateException.InvalidJobException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.LinkedList;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;

/**
 * CLASS: DependencyGraph
 * SYLLABUS TOPIC: Unit 2 - Adjacency Maps, Kahn's Cycle Check & BFS
 * WHAT IS THIS CLASS?: Validates a Job (empty, self-loop, missing prerequisite,
 * circular dependency via Kahn's O(V+E) algorithm) and exposes DAG edges and
 * downstream BFS traversal.
 */
public class DependencyGraph {
    private final Map<String, List<String>> dependencies = new LinkedHashMap<>();
    private final Map<String, List<String>> dependents = new LinkedHashMap<>();

    private DependencyGraph(Job job) {
        for (StepDefinition d : job.getSteps()) {
            dependencies.put(d.getId(), new ArrayList<>(d.getDependsOn()));
            dependents.put(d.getId(), new ArrayList<>());
        }
        for (StepDefinition d : job.getSteps()) {
            for (String prerequisite : d.getDependsOn()) {
                List<String> list = dependents.get(prerequisite);
                if (list != null) {
                    list.add(d.getId());
                }
            }
        }
    }

    public static DependencyGraph from(Job job) throws InvalidJobException {
        if (job == null || job.size() == 0) {
            throw new InvalidJobException("job has no steps");
        }
        for (StepDefinition d : job.getSteps()) {
            for (String dep : d.getDependsOn()) {
                if (dep.equals(d.getId())) {
                    throw new InvalidJobException(d.getId() + " depends on itself");
                }
                if (job.getStep(dep) == null) {
                    throw new InvalidJobException(
                            d.getId() + " depends on missing step " + dep);
                }
            }
        }
        DependencyGraph graph = new DependencyGraph(job);
        graph.verifyAcyclic();
        return graph;
    }

    private void verifyAcyclic() throws CycleDetectedException {
        Map<String, Integer> waitingFor = new HashMap<>();
        Queue<String> free = new LinkedList<>();

        for (String id : dependencies.keySet()) {
            int count = dependencies.get(id).size();
            waitingFor.put(id, count);
            if (count == 0) {
                free.add(id);
            }
        }

        List<String> order = new ArrayList<>();
        while (!free.isEmpty()) {
            String current = free.poll();
            order.add(current);
            for (String next : dependents.get(current)) {
                int left = waitingFor.get(next) - 1;
                waitingFor.put(next, left);
                if (left == 0) {
                    free.add(next);
                }
            }
        }

        if (order.size() != dependencies.size()) {
            List<String> stuck = new ArrayList<>(dependencies.keySet());
            stuck.removeAll(order);
            throw new CycleDetectedException("circular dependency among: " + stuck);
        }
    }

    public List<String> dependenciesOf(String id) {
        return new ArrayList<>(dependencies.get(id));
    }

    public List<String> dependentsOf(String id) {
        return new ArrayList<>(dependents.get(id));
    }

    public Set<String> allSteps() {
        return new LinkedHashSet<>(dependencies.keySet());
    }

    public int size() {
        return dependencies.size();
    }

    public Set<String> transitiveDependentsOf(String id) {
        Set<String> found = new LinkedHashSet<>();
        Queue<String> toVisit = new LinkedList<>();
        toVisit.add(id);

        while (!toVisit.isEmpty()) {
            String current = toVisit.poll();
            for (String next : dependents.get(current)) {
                if (found.add(next)) {
                    toVisit.add(next);
                }
            }
        }
        return found;
    }
}
