package net.i2pm.alps.verification;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.vocab.Alps;
import net.i2pm.alps.vocab.StandardPass;

/**
 * Rule B25: where X says {@code additionalGuardsAllowed = false} (at a state, behavior or subject), only the guards of X
 * may interrupt. That counts for guards that always return too, and for the macros that a state calls.
 */
final class AdditionalGuards {

    // Proposed, not yet in the ontology.
    static final String ALLOWED = Alps.NS + "additionalGuardsAllowed";

    /** A guard of Y that X does not have in some place, or for which that is not known. */
    private record Intruder(Guard guard, boolean known) { }

    private record Conflict(Intruder intruder, PassElement source) { }

    private final Context context;
    private final Subject xSubject;
    private final SubjectBehavior xBehavior;
    private final List<Guard> xGuards;
    /** IRI of a state of X to the state with the property: itself or one around it. */
    private final Map<String, PassElement> protectedStates = new LinkedHashMap<>();
    private final Map<Conflict, Set<String>> conflicts = new LinkedHashMap<>();
    private final Set<List<Object>> visited = new HashSet<>();
    private List<Guard> yGuards = List.of();

    /** The guard that the checked states belong to, or none: a guard of X and the one of Y that implements it. */
    private record Host(Guard x, Guard y) { }

    AdditionalGuards(Context context, Subject xSubject, SubjectBehavior xBehavior, List<Guard> xGuards) {
        this.context = context;
        this.xSubject = xSubject;
        this.xBehavior = xBehavior;
        this.xGuards = xGuards;
        for (State s : context.x.elements(State.class)) {
            if (!isForbidden(s)) continue;
            protectedStates.put(s.iri(), s);
            for (State inner : Segments.within(s)) protectedStates.putIfAbsent(inner.iri(), s);
        }
    }

    static boolean isForbidden(PassElement e) {
        return e.values(ALLOWED).stream().anyMatch(v -> v.equals("false") || v.equals("0"));
    }

    /** Checks a behavior of Y that implements the one of X, with the guards of its subject. */
    void check(SubjectBehavior yBehavior, List<Guard> yGuards) {
        this.yGuards = yGuards;
        Segments segments = Segments.of(yBehavior);
        for (State s : BehaviorCheck.states(yBehavior)) {
            List<State> places = new ArrayList<>(List.of(s));
            for (Segments.Path p : segments.pathsAround(s)) places.addAll(List.of(p.state(), segments.segmentOf(p)));
            Set<String> links = new LinkedHashSet<>();
            places.forEach(p -> links.addAll(links(p)));
            List<Intruder> intruders = yGuards.stream().filter(g -> g.whole() || g.states().contains(s))
                    .filter(g -> !isUnreadable(g) && inX(g).stream().noneMatch(x -> x.whole() || x.states().stream().anyMatch(t -> links.contains(t.iri()))))
                    .map(g -> new Intruder(g, true)).toList();
            check(s, links, isForbidden(xBehavior) ? xBehavior : null, intruders, new Host(null, null));
        }
        for (Guard g : yGuards) {
            for (Guard x : inX(g)) {
                Host host = new Host(x, g);
                checkInside(g.behavior(), yGuards.stream().filter(Guard::whole).flatMap(o -> intruder(o, host, Set.of()).stream()).toList(), host, null);
            }
        }
        report();
    }

    /**
     * This guard, if it can interrupt states inside a guard or macro (B24) and X does not have it there.
     *
     * @param links what the interrupted state implements, if the guard is limited to certain states
     */
    private Optional<Intruder> intruder(Guard g, Host host, Set<String> links) {
        if (g.equals(host.y()) || isUnreadable(g)) return Optional.empty();
        List<Guard> same = inX(g).stream().filter(x -> x.whole() || x.states().stream().anyMatch(t -> links.contains(t.iri()))).toList();
        if (host.y() == null) return same.isEmpty() ? Optional.of(new Intruder(g, true)) : Optional.empty();
        Optional<Boolean> above = g.isAbove(host.y(), context.y);
        if (above.isPresent() && !above.get()) return Optional.empty();
        List<Optional<Boolean>> known = same.stream().map(x -> x.isAbove(host.x(), context.x)).toList();
        if (known.contains(Optional.of(true))) return Optional.empty();
        return Optional.of(new Intruder(g, above.isPresent() && !known.contains(Optional.<Boolean>empty())));
    }

    /**
     * A macro or guard: all its states are interrupted by the same guards, and by those that name them.
     *
     * @param around what protects the state that calls the macro, or null
     */
    private void checkInside(SubjectBehavior provided, List<Intruder> intruders, Host host, PassElement around) {
        if (!visited.add(java.util.Arrays.asList(provided, intruders, host, around))) return;
        Set<String> links = new LinkedHashSet<>(context.implementedProvided(provided));
        links.add(provided.iri());
        PassElement source = links.stream().map(context::inX).flatMap(Optional::stream).filter(AdditionalGuards::isForbidden).findFirst().orElse(around);
        for (State s : BehaviorCheck.states(provided)) {
            Set<Intruder> all = new LinkedHashSet<>(intruders);
            yGuards.stream().filter(g -> !g.whole() && g.states().contains(s)).forEach(g -> intruder(g, host, links(s)).ifPresent(all::add));
            check(s, links(s), source, List.copyOf(all), host);
        }
    }

    private void check(State s, Set<String> links, PassElement behavior, List<Intruder> intruders, Host host) {
        PassElement source = links.stream().map(protectedStates::get).filter(java.util.Objects::nonNull).findFirst()
                .orElse(behavior != null ? behavior : isForbidden(xSubject) ? xSubject : null);
        PassElement found = source;
        if (source != null) {
            intruders.forEach(i -> conflicts.computeIfAbsent(new Conflict(i, source), k -> new LinkedHashSet<>()).add(Names.quoted(s)));
        }
        s.macroBehavior().ifPresent(m -> checkInside(m, intruders, host, found));
        // Y can also call the macro of X itself.
        for (PassElement m : s.related(StandardPass.referencesMacroBehavior)) {
            if (context.inX(m.iri()).orElse(null) instanceof SubjectBehavior macro) checkInside(macro, intruders, host, found);
        }
    }

    private void report() {
        conflicts.forEach((c, states) -> {
            SubjectBehavior guard = c.intruder().guard().behavior();
            String what = "interrupt " + String.join(", ", states);
            if (c.intruder().known()) {
                context.error("B25", c.source(), guard, "The guard " + Names.quoted(guard) + " can " + what + ", but "
                        + Names.quoted(c.source()) + " allows no additional guards.");
            } else {
                context.notSupported(false, guard, "Whether the guard " + Names.quoted(guard) + " can " + what
                        + " is not known, because a layer or its priority number is missing. " + Names.quoted(c.source())
                        + " allows no additional guards.");
            }
        });
        conflicts.clear();
    }

    private static Set<String> links(State s) {
        Set<String> result = new LinkedHashSet<>(Context.implemented(s));
        result.add(s.iri());
        return result;
    }

    private List<Guard> inX(Guard y) {
        Set<String> links = context.implementedProvided(y.behavior());
        return xGuards.stream().filter(x -> links.contains(x.behavior().iri())).toList();
    }

    /** Whether it implements a guard of X that cannot be checked, which is reported elsewhere. */
    private boolean isUnreadable(Guard y) {
        Set<String> links = context.implementedProvided(y.behavior());
        return Guard.of(xSubject, context.x).stream()
                .anyMatch(b -> links.contains(b.iri()) && xGuards.stream().noneMatch(g -> g.behavior().equals(b)));
    }

    /** A subject of X without a behavior can forbid guards as well. */
    static void checkWithoutBehavior(Context context, Subject x, Subject y) {
        if (!isForbidden(x)) return;
        Set<String> own = new HashSet<>();
        Guard.of(x, context.x).forEach(b -> own.add(b.iri()));
        for (SubjectBehavior b : Guard.of(y, context.y)) {
            if (context.implementedProvided(b).stream().anyMatch(own::contains)) continue;
            context.error("B25", x, b, Names.quoted(y) + " has the guard " + Names.quoted(b) + ", but " + Names.quoted(x)
                    + " allows no additional guards.");
        }
    }

    /** Reports where the property stands in X without being understood. */
    static void checkPlaces(Context context, Set<String> subjects, Set<SubjectBehavior> behaviors) {
        for (PassElement e : context.x.elements(PassElement.class)) {
            if (!isForbidden(e) || e instanceof State || e instanceof Subject && subjects.contains(e.iri())) continue;
            if (e instanceof SubjectBehavior b && (Context.isProvided(b) || behaviors.contains(b))) continue;
            context.notSupported(true, e, "additionalGuardsAllowed at " + Names.quoted(e)
                    + " is not supported. It can stand at a state, a behavior or a subject that is not an extension.");
        }
    }
}
