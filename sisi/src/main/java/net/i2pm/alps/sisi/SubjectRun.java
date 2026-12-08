package net.i2pm.alps.sisi;

import net.i2pm.alps.snapshot.BehaviorSnapshot;
import net.i2pm.alps.snapshot.ElementSnapshot;
import net.i2pm.alps.snapshot.StateSnapshot;
import net.i2pm.alps.snapshot.SubjectSnapshot;

import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The simulation of one behavior: its path tree, results and findings. Used for subjects (their base behavior)
 * and for macro behaviors. Port of the single-subject part of {@code SiSi_Subject}.
 */
class SubjectRun {

    final String name;
    final String iri;
    final BehaviorSnapshot behavior;
    final SiSiSettings settings;
    final Simulation simulation;
    private final Set<String> visitedTransitions = new HashSet<>();
    PathTree root;
    final Map<StateSnapshot, Double> endStateChances = new LinkedHashMap<>();

    SubjectRun(String name, String iri, BehaviorSnapshot behavior, Simulation simulation) {
        this.name = name;
        this.iri = iri;
        this.behavior = behavior;
        this.settings = simulation.settings;
        this.simulation = simulation;
    }

    /** Builds the path tree and computes the times (communication not yet included). */
    void run() {
        if (behavior == null) {
            finding(Finding.Severity.WARNING, null, "Warning! No SBD found for subject: " + name);
            return;
        }
        StateSnapshot start = behavior.initialState().orElse(null);
        if (start == null) {
            finding(Finding.Severity.WARNING, null, "Warning! No Start State found in SBD of: " + name);
            return;
        }
        root = PathTree.root(this, start);
        if (root == null) {
            finding(Finding.Severity.ERROR, null, "Could not find a route to an end state in SBD of: " + name);
            return;
        }
        checkAllStatesAndTransitionsInAPath();
        root.normalizeReceiveChances();
        root.determineResultingWaitingTime(PathTree.ResponseTimes.UNKNOWN);
        root.computeDurations();
        root.sumUpChancesForPathsToEndState(1, endStateChances);
        reportEndStateChances();
    }

    /**
     * Every state and transition of the behavior should lie on a path from the start state ({@code
     * checkIfAllStatesAndTransitionsInSIDareInAPath}); group states are containers and do not count.
     */
    private void checkAllStatesAndTransitionsInAPath() {
        Set<String> inTree = new HashSet<>(visitedTransitions);
        collect(root, inTree);
        for (StateSnapshot s : behavior.states()) {
            if (s.kind() != net.i2pm.alps.api.State.Kind.GROUP && !inTree.contains(s.iri())) {
                finding(Finding.Severity.WARNING, s, "shape: " + PathTree.describe(s).substring("state: ".length())
                        + " not in a valid path");
            }
        }
        for (var t : behavior.transitions()) {
            if (!inTree.contains(t.iri())) {
                finding(Finding.Severity.WARNING, t, "shape: " + PathTree.describe(t) + " not in a valid path");
            }
        }
    }

    /** States SiSi registers in the tree: those of nodes that have child paths. */
    private static void collect(PathTree p, Set<String> into) {
        if (p.state != null && !p.children.isEmpty()) into.add(p.state.iri());
        for (PathTree c : p.children.values()) collect(c, into);
    }

    private void reportEndStateChances() {
        double sum = 0;
        for (Map.Entry<StateSnapshot, Double> e : endStateChances.entrySet()) {
            sum += e.getValue();
            if (e.getValue() <= 0) {
                finding(Finding.Severity.WARNING, e.getKey(), "Warning: 0% chance to reach end state: "
                        + e.getKey().label().orElse(e.getKey().name()) + "(ID: " + e.getKey().name()
                        + "). -> Possible errors in process model!");
            }
        }
        if (sum < settings.warningLevelForPathChances()) {
            finding(Finding.Severity.NOTE, null, "Note: Sum of chances to reach an end states in subject " + name
                    + " is: " + sum + " . -> This could be an indicator for errors if the behavior is linear (should"
                    + " be close to 1,0) . However, if your behavior is cyclic, this is relatively normal.");
        }
    }

    /** Whether this is the first time the tree reaches the transition (SiSi checks each transition once). */
    boolean firstVisit(ElementSnapshot transition) {
        return visitedTransitions.add(transition.iri());
    }

    void finding(Finding.Severity severity, ElementSnapshot element, String message) {
        simulation.report(new Finding(severity, name, element == null ? iri : element.iri(), message));
    }

    void findingOnce(Finding.Severity severity, ElementSnapshot element, String message) {
        finding(severity, element, message);  // the simulation drops repeated findings
    }

    MacroRun macro(BehaviorSnapshot macroBehavior, StateSnapshot caller) {
        return simulation.macro(macroBehavior, this, caller);
    }

    SubjectResult result(SubjectSnapshot subject) {
        Map<String, Double> chances = new LinkedHashMap<>();
        endStateChances.forEach((s, c) -> chances.put(s.name(), c));
        if (root == null) {
            return new SubjectResult(name, iri, false, TimeStats.ZERO, TimeStats.ZERO, TimeStats.ZERO, CostStats.ZERO,
                    chances, 0, 0, 0);
        }
        double sum = chances.values().stream().mapToDouble(Double::doubleValue).sum();
        return new SubjectResult(name, iri, true, root.overall.toStats(), root.overallWaiting.toStats(),
                root.overallBilled.toStats(), root.overallCost.toStats(), chances, sum, root.size(), root.maxDepth());
    }

    List<StateSnapshot> endStates() {
        return List.copyOf(endStateChances.keySet());
    }
}
