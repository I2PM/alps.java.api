package net.i2pm.alps.verification;

import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.vocab.StandardPass;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * A guard of a subject, seen from the behavior it guards (rules B20 to B23).
 *
 * @param behavior what the guard does
 * @param first    the state it starts in
 * @param states   the states it guards; empty if it guards the whole behavior
 * @param whole    whether it guards the whole behavior
 * @param returns  whether it can return to the interrupted state
 * @param jumps    the states of the guarded behavior where it can continue instead
 * @param ends     whether the process can end inside the guard
 */
record Guard(SubjectBehavior behavior, State first, List<State> states, boolean whole, boolean returns, Set<State> jumps,
             boolean ends) {

    static boolean isGuard(SubjectBehavior b) {
        return b.kind() == SubjectBehavior.Kind.GUARD
                || b.subject().filter(s -> s.kind() == Subject.Kind.GUARD_EXTENSION).isPresent();
    }

    /** Whether a guard can interrupt the normal behavior of its subject at all (B27). */
    enum Status { ACTIVE, DEACTIVATED, UNCLEAR }

    /**
     * Rule B27: a guard on a layer with a lower priority (a greater number) than the normal behavior is deactivated. With
     * extension layers the normal behavior can lie on several layers. If a priority is missing, the guard is active.
     */
    static Status status(SubjectBehavior guard, Subject subject, PassProcessModel model) {
        List<ModelLayer> normal = model.layers().stream().filter(l -> l.subjects().contains(subject)).toList();
        List<ModelLayer> own = model.layers().stream()
                .filter(l -> guard.subject().filter(s -> !s.equals(subject) && l.subjects().contains(s)).isPresent()).toList();
        if (own.stream().anyMatch(normal::contains)) return Status.ACTIVE;
        OptionalInt priority = own.stream().map(ModelLayer::priority).filter(OptionalInt::isPresent).mapToInt(OptionalInt::getAsInt).min();
        List<Integer> others = normal.stream().map(ModelLayer::priority).filter(OptionalInt::isPresent).map(OptionalInt::getAsInt).toList();
        if (priority.isEmpty() || others.stream().allMatch(p -> priority.getAsInt() < p)) return Status.ACTIVE;
        return others.stream().allMatch(p -> priority.getAsInt() > p) ? Status.DEACTIVATED : Status.UNCLEAR;
    }

    /** The guard behaviors of a subject that can become active: its own and those of its guard extensions. */
    static List<SubjectBehavior> of(Subject subject, PassProcessModel model) {
        return all(subject, model).stream().filter(b -> status(b, subject, model) != Status.DEACTIVATED).toList();
    }

    /** The guard behaviors of a subject, including deactivated ones. */
    static List<SubjectBehavior> all(Subject subject, PassProcessModel model) {
        Set<SubjectBehavior> result = new LinkedHashSet<>(subject.behaviors());
        for (Subject s : model.subjects()) {
            if (s.extendedSubject().filter(subject::equals).isPresent()) result.addAll(s.behaviors());
        }
        return result.stream().filter(b -> isGuard(b) && !b.states().isEmpty()).toList();
    }

    /** A behavior and all macros it calls, directly or through other macros. */
    static Set<SubjectBehavior> withMacros(SubjectBehavior behavior) {
        Set<SubjectBehavior> result = new LinkedHashSet<>();
        Deque<SubjectBehavior> todo = new ArrayDeque<>(List.of(behavior));
        while (!todo.isEmpty()) {
            SubjectBehavior b = todo.poll();
            if (result.add(b)) BehaviorCheck.states(b).forEach(s -> s.macroBehavior().ifPresent(todo::add));
        }
        return result;
    }

    /** Whether it is limited to certain states and one of them is in this behavior or a macro it calls. */
    boolean isLimitedTo(SubjectBehavior behavior) {
        return !whole && withMacros(behavior).stream().flatMap(b -> BehaviorCheck.states(b).stream()).anyMatch(states::contains);
    }

    /** The first state of a guard: its initial state, or its only guard receive state. */
    static Optional<State> first(SubjectBehavior guard) {
        return guard.initialState().or(() -> {
            List<State> receives = guard.states().stream()
                    .filter(s -> s.typeIris().stream().anyMatch(t -> t.endsWith("#GuardReceiveState"))).toList();
            return receives.size() == 1 ? Optional.of(receives.getFirst()) : Optional.empty();
        });
    }

    /** Reads a guard whose elements are all supported. */
    static Guard read(SubjectBehavior guard) {
        boolean returns = false;
        boolean ends = false;
        Set<State> jumps = new LinkedHashSet<>();
        State first = first(guard).orElseThrow();
        Set<State> seen = new LinkedHashSet<>(Set.of(first));
        Deque<State> todo = new ArrayDeque<>(seen);
        while (!todo.isEmpty()) {
            State s = todo.poll();
            List<State> next = s.outgoingTransitions().stream().filter(BehaviorCheck::isFlow)
                    .map(Transition::target).flatMap(Optional::stream).toList();
            if (s.kind() == State.Kind.RETURN_TO_ORIGIN) returns = true;
            else if (s.kind() == State.Kind.REFERENCE) s.referencedState().ifPresent(jumps::add);
            else if (s.isEndState() || next.isEmpty()) ends = true;
            for (State n : next) {
                if (seen.add(n)) todo.add(n);
            }
        }
        return new Guard(guard, first, guard.guardedStates(), guard.related(StandardPass.guardsState).isEmpty(), returns, jumps, ends);
    }

    /**
     * Rule B24: whether this guard is on a layer with a higher priority (a smaller number) than the other one, so that it
     * can interrupt it. Empty if the model does not say.
     */
    Optional<Boolean> isAbove(Guard other, PassProcessModel model) {
        OptionalInt own = layer(model);
        OptionalInt theirs = other.layer(model);
        return own.isEmpty() || theirs.isEmpty() ? Optional.empty() : Optional.of(own.getAsInt() < theirs.getAsInt());
    }

    private OptionalInt layer(PassProcessModel model) {
        return behavior.subject().stream().flatMap(s -> model.layers().stream().filter(l -> l.subjects().contains(s)))
                .map(ModelLayer::priority).filter(OptionalInt::isPresent).mapToInt(OptionalInt::getAsInt).min();
    }

    /** Whether the interrupted state is always resumed, so that the guard changes nothing. */
    boolean alwaysReturns() {
        return returns && !ends && jumps.isEmpty();
    }
}
