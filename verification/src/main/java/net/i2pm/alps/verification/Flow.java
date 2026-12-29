package net.i2pm.alps.verification;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/**
 * The runs through a behavior, as a graph of numbered states. The questions the behavior rules ask are answered by
 * searching pairs of a state and a memory (which of the interesting states the run has visited).
 */
final class Flow {

    /** A state of the behavior together with what the run remembers. */
    record Step(int state, int memory) { }

    /** Why an obligation can fail, with an example run. */
    record Failure(Kind kind, List<Integer> run) {
        enum Kind {
            /** The run can end without it. */
            ENDS,
            /** It can never happen, whatever the run does. */
            UNREACHABLE,
            /** The run can get to where it can never happen any more. */
            TRAPPED
        }
    }

    private final List<Set<Integer>> next = new ArrayList<>();
    private final BitSet ends = new BitSet();
    /** States that stand for a guard interrupting the state before. */
    private final BitSet guards = new BitSet();
    /** Those of them that the specification has too, so that what they skip is allowed. */
    private final BitSet permitted = new BitSet();
    /** Places where a more detailed model can still add something, so that nothing is certain about them (C2). */
    private final BitSet gaps = new BitSet();
    int initial = -1;

    int addState(boolean end) {
        next.add(new java.util.TreeSet<>());
        if (end) ends.set(next.size() - 1);
        return next.size() - 1;
    }

    /** Adds the interruption of {@code interrupted} by a guard. */
    int addGuard(int interrupted, boolean end, boolean allowed) {
        int guard = addState(end);
        guards.set(guard);
        if (allowed) permitted.set(guard);
        addTransition(interrupted, guard);
        return guard;
    }

    void setEnd(int state) {
        ends.set(state);
    }

    void setGap(int state) {
        gaps.set(state);
    }

    boolean isGap(int state) {
        return gaps.get(state);
    }

    boolean isPermitted(int state) {
        return permitted.get(state);
    }

    /** The guards that can interrupt a state without the specification having them. */
    List<Integer> additionalGuards(int state) {
        return next.get(state).stream().filter(n -> guards.get(n) && !permitted.get(n)).toList();
    }

    Set<Integer> next(int state) {
        return next.get(state);
    }

    void addTransition(int from, int to) {
        next.get(from).add(to);
    }

    boolean canEnd(int state) {
        // Waiting for a guard is no way on.
        return ends.get(state) || !guards.get(state) && next.get(state).stream().allMatch(guards::get);
    }

    /** All states a run can be in after {@code from}, including the start states themselves. */
    Set<Integer> reachable(Collection<Integer> from) {
        Set<Integer> seen = new HashSet<>(from);
        Deque<Integer> todo = new ArrayDeque<>(from);
        while (!todo.isEmpty()) {
            for (int n : next.get(todo.poll())) {
                if (seen.add(n)) todo.add(n);
            }
        }
        return seen;
    }

    /** Whether a run can come back to {@code state} (all numbers of it are the {@code same}), other than by a permitted guard. */
    boolean isInLoop(int state, Predicate<Integer> same) {
        return next.get(state).stream().anyMatch(n -> find(n, 0, (s, m) -> 0, s -> same.test(s.state()), s -> false) != null);
    }

    /** The shortest run from the initial state to {@code state}, without {@code state} itself; empty if there is none. */
    List<Integer> runTo(int state) {
        if (initial < 0) return List.of();
        List<Integer> run = findAll(initial, 0, (s, m) -> 0, s -> s.state() == state, s -> false);
        return run == null ? List.of() : run.subList(0, run.size() - 1);
    }

    /**
     * The shortest run from {@code start} to a step that {@code wanted} accepts, or null. The memory of a step follows
     * from the state entered and the memory before; runs are not followed beyond steps that {@code stop} accepts, nor
     * into permitted guards.
     */
    List<Integer> find(int start, int memory, BiFunction<Integer, Integer, Integer> remember, Predicate<Step> wanted,
                       Predicate<Step> stop) {
        return first(explore(start, memory, remember, wanted, s -> stop.test(s) || permitted.get(s.state())),
                s -> wanted.test(s) && !permitted.get(s.state()));
    }

    /** The same, but also through permitted guards. */
    List<Integer> findAll(int start, int memory, BiFunction<Integer, Integer, Integer> remember, Predicate<Step> wanted,
                          Predicate<Step> stop) {
        return first(explore(start, memory, remember, wanted, stop), wanted);
    }

    private static List<Integer> first(Map<Step, Step> from, Predicate<Step> wanted) {
        for (Step s : from.keySet()) {
            if (wanted.test(s)) return run(from, s);
        }
        return null;
    }

    /**
     * Whether every run from {@code start} fulfils an obligation. A step owes something as long as {@code open} accepts
     * it; {@code settled} accepts the steps after which a run need not be followed. A permitted guard settles everything.
     *
     * @return null if every run does, else why not
     */
    Failure obligation(int start, int memory, BiFunction<Integer, Integer, Integer> remember, Predicate<Step> owing,
                       Predicate<Step> settling) {
        Predicate<Step> open = s -> owing.test(s) && !permitted.get(s.state());
        Predicate<Step> settled = s -> settling.test(s) || permitted.get(s.state());
        Map<Step, Step> from = explore(start, memory, remember, s -> false, settled);
        Set<Step> good = new HashSet<>();
        Map<Step, List<Step>> back = new HashMap<>();
        for (Step s : from.keySet()) {
            if (!open.test(s)) good.add(s);
            if (settled.test(s)) continue;
            for (int n : next.get(s.state())) {
                back.computeIfAbsent(new Step(n, remember.apply(n, s.memory())), k -> new ArrayList<>()).add(s);
            }
        }
        // Everything from which a step that owes nothing can be reached.
        Deque<Step> todo = new ArrayDeque<>(good);
        while (!todo.isEmpty()) {
            for (Step s : back.getOrDefault(todo.poll(), List.of())) {
                if (good.add(s)) todo.add(s);
            }
        }
        for (Step s : from.keySet()) {
            if (open.test(s) && canEnd(s.state())) return new Failure(Failure.Kind.ENDS, run(from, s));
        }
        Step first = from.keySet().iterator().next();
        if (!good.contains(first)) return new Failure(Failure.Kind.UNREACHABLE, List.of(start));
        for (Step s : from.keySet()) {
            if (!good.contains(s)) return new Failure(Failure.Kind.TRAPPED, run(from, s));
        }
        return null;
    }

    /** All steps in the order of a breadth-first search, each with the step it was first reached from. */
    private Map<Step, Step> explore(int start, int memory, BiFunction<Integer, Integer, Integer> remember,
                                    Predicate<Step> wanted, Predicate<Step> stop) {
        Map<Step, Step> from = new LinkedHashMap<>();
        Step first = new Step(start, remember.apply(start, memory));
        from.put(first, null);
        Deque<Step> todo = new ArrayDeque<>(List.of(first));
        while (!todo.isEmpty()) {
            Step s = todo.poll();
            if (wanted.test(s)) return from;
            if (stop.test(s)) continue;
            for (int n : next.get(s.state())) {
                Step t = new Step(n, remember.apply(n, s.memory()));
                if (!from.containsKey(t)) {
                    from.put(t, s);
                    todo.add(t);
                }
            }
        }
        return from;
    }

    private static List<Integer> run(Map<Step, Step> from, Step end) {
        java.util.LinkedList<Integer> run = new java.util.LinkedList<>();
        for (Step s = end; s != null; s = from.get(s)) run.addFirst(s.state());
        return List.copyOf(run);
    }
}
