package net.i2pm.alps.verification;

import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Transition;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Flattens a choice segment (rule H1): every combination of where its paths are becomes a situation of its own, with
 * steps between them. Segments in a path are flattened in the same way, as a part of the place where that path is.
 */
final class Situations {

    /**
     * Where a path is: the state in it, or the path itself when it is finished. Before it starts there is null instead.
     *
     * @param inner where the paths of the state are if it is a choice segment itself, else empty
     */
    record Place(State state, List<Place> inner) { }

    /** The state the run entered last (null if it only finished a path) together with where all paths are. */
    record Situation(State entered, List<Place> at) { }

    /** A step to another situation. {@code by} is null for the start of a path. */
    record Step(Transition by, Situation to) { }

    final State segment;
    final int part;
    /** The number of each situation, and those whose steps are not known yet. */
    final Map<Situation, Integer> known = new HashMap<>();
    final Deque<Situation> todo = new ArrayDeque<>();
    /** What stands for the time after the segment if an abstract model leaves that open, or -1. */
    int gap = -1;
    private final Segments segments;

    Situations(Segments segments, State segment, int part) {
        this.segments = segments;
        this.segment = segment;
        this.part = part;
    }

    Situation start() {
        return new Situation(segment, enter(segment).inner());
    }

    private Place enter(State s) {
        return new Place(s, Collections.unmodifiableList(Arrays.asList(new Place[segments.paths(s).size()])));
    }

    List<Step> steps(Situation now) {
        return steps(segment, now.at());
    }

    private List<Step> steps(State of, List<Place> at) {
        List<Step> result = new ArrayList<>();
        for (int p = 0; p < at.size(); p++) {
            Segments.Path path = segments.paths(of).get(p);
            Place place = at.get(p);
            if (place == null) {
                result.add(new Step(null, new Situation(path.first(), with(at, p, enter(path.first())))));
                continue;
            }
            if (place.state().equals(path.state())) continue;
            boolean finished = canLeave(place);
            for (Transition t : exits(place.state())) {
                if (!finished && !isAnytime(t)) continue;
                State target = t.target().orElseThrow();
                result.add(new Step(t, new Situation(target.equals(path.state()) ? null : target, with(at, p, enter(target)))));
            }
            for (Step s : steps(place.state(), place.inner())) {
                result.add(new Step(s.by(), new Situation(s.to().entered(), with(at, p, new Place(place.state(), s.to().at())))));
            }
        }
        return result;
    }

    private static List<Place> with(List<Place> at, int p, Place place) {
        List<Place> result = new ArrayList<>(at);
        result.set(p, place);
        return Collections.unmodifiableList(result);
    }

    static List<Transition> exits(State s) {
        return s.outgoingTransitions().stream().filter(BehaviorCheck::isFlow).toList();
    }

    /** A timeout or a cancellation leaves a segment whatever its paths have done. */
    static boolean isAnytime(Transition t) {
        return t.kind() == Transition.Kind.TIME || t.kind() == Transition.Kind.USER_CANCEL;
    }

    boolean canLeave(Situation now) {
        return canLeave(new Place(segment, now.at()));
    }

    /** Whether every path of a segment is finished or need not be (H2). Every other state can be left. */
    private boolean canLeave(Place place) {
        for (int p = 0; p < place.inner().size(); p++) {
            Segments.Path path = segments.paths(place.state()).get(p);
            Place at = place.inner().get(p);
            if (at == null) {
                if (!path.optionalToStart()) return false;
                // A state without an exit finishes its path.
            } else if (!at.state().equals(path.state()) && !path.optionalToEnd() && !(exits(at.state()).isEmpty() && canLeave(at))) {
                return false;
            }
        }
        return true;
    }

    /**
     * Rule H7: where a guard continues that jumps to a state in a path. The other paths stay where they are; if the
     * segment was not active ({@code now} is null), they have not started.
     */
    Situation jump(Situation now, State target) {
        return new Situation(target, jump(new Place(segment, now == null ? enter(segment).inner() : now.at()), target).inner());
    }

    private Place jump(Place from, State target) {
        List<Segments.Path> paths = segments.paths(from.state());
        for (int p = 0; p < paths.size(); p++) {
            for (State s : paths.get(p).inner()) {
                if (s.equals(target)) return new Place(from.state(), with(from.inner(), p, enter(target)));
                if (segments.pathsAround(target).stream().noneMatch(q -> segments.paths(s).contains(q))) continue;
                Place now = from.inner().get(p);
                return new Place(from.state(), with(from.inner(), p, jump(now != null && now.state().equals(s) ? now : enter(s), target)));
            }
        }
        throw new IllegalArgumentException(target.iri());
    }

    /** Where the paths of a segment are while it is active in a situation, or null. */
    Place find(Situation now, State wanted) {
        return find(new Place(segment, now.at()), wanted);
    }

    private static Place find(Place place, State wanted) {
        if (place == null) return null;
        if (place.state().equals(wanted)) return place;
        for (Place p : place.inner()) {
            Place found = find(p, wanted);
            if (found != null) return found;
        }
        return null;
    }

    boolean isFinished(Place place) {
        return canLeave(place);
    }
}
