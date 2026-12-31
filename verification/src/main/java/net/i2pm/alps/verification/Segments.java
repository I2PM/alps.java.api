package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.vocab.StandardPass;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The choice segments of a behavior (rules H1 to H10): groups of paths that run in any sequence, their steps mixed. */
final class Segments {

    /** One path: where it starts, and the states in it, but not what lies in a choice segment among them. A transition to the path itself finishes it. */
    record Path(State state, State first, List<State> inner, boolean optionalToStart, boolean optionalToEnd) {

        boolean contains(State s) {
            return s.equals(state) || inner.contains(s);
        }

        /** The transitions inside the path, with those that finish it, but without the one to its first state. */
        List<Transition> transitions(SubjectBehavior behavior) {
            return behavior.transitions().stream().filter(t -> t.source().filter(inner::contains).isPresent()
                    && t.target().filter(this::contains).isPresent()).toList();
        }
    }

    /**
     * Something wrong with a behavior itself, whatever it implements (H6).
     *
     * @param incomplete whether something is only missing, which is no mistake in a specification
     */
    record Problem(PassElement element, String message, boolean incomplete) {
        Problem(PassElement element, String message) {
            this(element, message, false);
        }
    }

    private final Map<State, List<Path>> paths = new LinkedHashMap<>();
    private final Map<State, Path> pathOf = new LinkedHashMap<>();
    private final List<Problem> problems = new ArrayList<>();

    private Segments() { }

    static Segments of(SubjectBehavior behavior) {
        Segments result = new Segments();
        for (State s : BehaviorCheck.states(behavior)) {
            if (s.kind() == State.Kind.CHOICE_SEGMENT) result.read(s, behavior);
        }
        for (State s : BehaviorCheck.states(behavior)) {
            if (s.kind() == State.Kind.CHOICE_SEGMENT_PATH && result.paths.values().stream().flatMap(List::stream).noneMatch(p -> p.state().equals(s))
                    && result.problems.stream().noneMatch(p -> p.element().equals(s))) {
                result.problems.add(new Problem(s, "The path " + Names.quoted(s) + " lies in no choice segment of its behavior."));
            }
        }
        for (State s : result.paths.keySet()) {
            if (result.pathsAround(s).stream().anyMatch(p -> result.paths.get(s).contains(p))) {
                result.problems.add(new Problem(s, "The choice segment " + Names.quoted(s) + " lies in itself."));
                return result;
            }
        }
        if (!result.isEmpty()) result.check(behavior);
        return result;
    }

    private void read(State segment, SubjectBehavior behavior) {
        List<Path> own = new ArrayList<>();
        for (State p : segment.innerStates()) {
            if (p.kind() != State.Kind.CHOICE_SEGMENT_PATH) {
                problems.add(new Problem(p, Names.quoted(p) + " lies in the choice segment " + Names.quoted(segment) + ", but in none of its paths."));
                continue;
            }
            Set<State> inner = new LinkedHashSet<>();
            Set<State> deeper = new LinkedHashSet<>(); // some tools list these in the outer path too
            List<State> todo = new ArrayList<>(p.innerStates());
            while (!todo.isEmpty()) {
                State s = todo.removeFirst();
                if (!inner.add(s)) continue;
                if (s.kind() == State.Kind.CHOICE_SEGMENT) deeper.addAll(within(s));
                else todo.addAll(s.innerStates());
            }
            inner.removeAll(deeper);
            Optional<State> first = p.initialInnerState().or(() -> behavior.transitions().stream()
                    .filter(t -> t.source().filter(p::equals).isPresent()).map(Transition::target).flatMap(Optional::stream).findFirst());
            if (first.isEmpty() || !inner.contains(first.get())) {
                problems.add(new Problem(p, "The path " + Names.quoted(p) + " has no first state."));
                continue;
            }
            Path path = new Path(p, first.get(), List.copyOf(inner), isTrue(p, StandardPass.isOptionalToStartChoiceSegmentPath,
                    StandardPass.OptionalToStartChoiceSegmentPath), isTrue(p, StandardPass.isOptionalToEndChoiceSegmentPath,
                    StandardPass.OptionalToEndChoiceSegmentPath));
            own.add(path);
            pathOf.put(p, path);
            for (State s : inner) {
                Path other = pathOf.put(s, path);
                if (other != null) {
                    problems.add(new Problem(s, Names.quoted(s) + " lies in the paths " + Names.quoted(other.state()) + " and " + Names.quoted(p) + "."));
                }
            }
        }
        paths.put(segment, own);
    }

    /** Everything in a state, on all levels. */
    static Set<State> within(State s) {
        Set<State> result = new LinkedHashSet<>();
        List<State> todo = new ArrayList<>(s.innerStates());
        while (!todo.isEmpty()) {
            State inner = todo.removeFirst();
            if (result.add(inner)) todo.addAll(inner.innerStates());
        }
        return result;
    }

    private static boolean isTrue(State path, String property, String type) {
        return path.hasType(type) || path.values(property).stream().anyMatch(v -> v.equalsIgnoreCase("true") || v.equals("1"));
    }

    private void check(SubjectBehavior behavior) {
        for (Transition t : behavior.transitions()) {
            if (!BehaviorCheck.isFlow(t) || t.source().isEmpty() || t.target().isEmpty()) continue;
            Path from = pathOf.get(t.source().get());
            Path to = pathOf.get(t.target().get());
            if (from == to) continue;
            problems.add(new Problem(t, "The transition " + Names.quoted(t) + (from != null ? " leaves the path " + Names.quoted(from.state())
                    : " leads into the path " + Names.quoted(to.state())) + ". Only the whole choice segment can be entered and left."));
        }
        pathOf.forEach((s, path) -> {
            if (s.isEndState() || s.kind() == State.Kind.RETURN_TO_ORIGIN) {
                problems.add(new Problem(s, Names.quoted(s) + " ends the behavior inside the path " + Names.quoted(path.state()) + "."));
            }
        });
        for (State segment : paths.keySet()) {
            if (pathOf.get(segment) == null && !segment.isEndState() && segment.outgoingTransitions().stream().noneMatch(BehaviorCheck::isFlow)) {
                problems.add(new Problem(segment, "No transition leaves the choice segment " + Names.quoted(segment) + ".", true));
            }
        }
    }

    boolean isEmpty() {
        return paths.isEmpty();
    }

    List<Problem> problems() {
        return problems;
    }

    Set<State> segments() {
        return paths.keySet();
    }

    List<Path> paths(State segment) {
        return paths.getOrDefault(segment, List.of());
    }

    /** The paths around a state, from the inside to the outside; more than one if choice segments are nested. */
    List<Path> pathsAround(State s) {
        List<Path> result = new ArrayList<>();
        Path p = pathOf.get(s);
        while (p != null && !result.contains(p)) {
            result.add(p);
            p = pathOf.get(segmentOf(p));
        }
        return result;
    }

    State segmentOf(Path path) {
        return paths.entrySet().stream().filter(e -> e.getValue().contains(path)).findFirst().orElseThrow().getKey();
    }

    /** The path a state lies in or is; null for all others. If segments are nested, it is the innermost one. */
    Path pathOf(State s) {
        return pathOf.get(s);
    }

    /**
     * Rule H7: a guard guards a choice segment as a whole or not at all. Returns the guard with the segments and all
     * states in them, or null after adding what is wrong to {@code wrong}.
     */
    Guard withInside(Guard guard, List<String> wrong) {
        Set<State> states = new LinkedHashSet<>(guard.states());
        for (State segment : paths.keySet()) {
            if (pathOf.get(segment) != null) continue; // guarded with the segment around it
            Set<State> inside = new LinkedHashSet<>(within(segment));
            // A path or segment that is named stands for all states in it.
            Set<State> named = new LinkedHashSet<>();
            for (State s : inside) {
                if (!guard.states().contains(s)) continue;
                named.add(s);
                if (s.kind() != State.Kind.GROUP) named.addAll(within(s));
            }
            if (!guard.states().contains(segment)) {
                if (named.isEmpty()) continue;
                if (inside.stream().anyMatch(s -> !named.contains(s) && s.kind() != State.Kind.GROUP && s.kind() != State.Kind.CHOICE_SEGMENT
                        && s.kind() != State.Kind.CHOICE_SEGMENT_PATH)) {
                    wrong.add("guards only a part of the choice segment " + Names.quoted(segment) + ". It must guard all of it or nothing");
                }
            }
            states.add(segment);
            states.addAll(inside);
        }
        return wrong.isEmpty() ? new Guard(guard.behavior(), guard.first(), List.copyOf(states), guard.whole(), guard.returns(), guard.jumps(), guard.ends())
                : null;
    }

    boolean isInside(Transition t) {
        return t.source().filter(pathOf::containsKey).isPresent() || t.target().filter(pathOf::containsKey).isPresent();
    }
}
