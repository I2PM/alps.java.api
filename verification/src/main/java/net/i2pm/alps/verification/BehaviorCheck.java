package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.api.Transition.AlpsType;
import net.i2pm.alps.vocab.Alps;
import net.i2pm.alps.vocab.StandardPass;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.BiFunction;
import java.util.function.Predicate;

/**
 * Compares one behavior of X with the behavior of the subject of Y that implements it, or a macro or guard of
 * X with the one of Y that implements it (rules B1 to B23). What a macro called by Y does inside is a detail of the state that calls it.
 */
final class BehaviorCheck {

    /** Groups larger than this would take too long to check. */
    private static final int MAX_GROUP = 12;

    /** A rule drawn in X as a transition. Origins or targets are several states if they are a group. */
    record Edge(Transition transition, AlpsType type, List<State> origins, List<State> targets,
                        boolean fromGroup, boolean toGroup) {

        /** Whether B must come after A. */
        boolean triggers() {
            return type == AlpsType.NONE || type == AlpsType.TRIGGER || type == AlpsType.FINALIZED;
        }

        /** Whether B may only come after A. */
        boolean precedes() {
            return type == AlpsType.NONE || type == AlpsType.PRECEDENCE || type == AlpsType.FINALIZED;
        }

        String rule() {
            if (fromGroup) return "B13";
            if (toGroup) return "B12";
            return switch (type) {
                case TRIGGER -> "B5";
                case PRECEDENCE -> "B6";
                case FINALIZED -> "B9";
                case FLOW_RESTRICTOR -> "B10";
                case ADVICE -> "B15";
                case NONE -> "B7";
            };
        }
    }

    /** More situations in one choice segment are not checked. */
    private static final int MAX_SITUATIONS = 100_000;

    private final Context context;
    /** IRI of a subject of X to the subjects and groups of Y that may be the partner of a message in its place. */
    private final Map<String, List<Subject>> implementers;
    private final List<Exchange> xExchanges;
    private final Subject xSubject;
    private final Subject ySubject;
    private final SubjectBehavior xBehavior;
    private final SubjectBehavior yBehavior;
    /** The subjects of Y that share the behavior of X, and their behaviors: normally only one (S11). */
    private final List<Subject> parts;
    private final List<SubjectBehavior> yBehaviors;

    private final Flow flow = new Flow();
    private final List<State> yStates = new ArrayList<>();
    private final Map<State, Integer> number = new HashMap<>();
    /** The number in {@link #parts} of the subject each state of Y belongs to. */
    private final Map<Integer, Integer> partOf = new HashMap<>();
    /** IRI of a state of X to the numbers of the states of Y that implement it. */
    private final Map<String, Set<Integer>> impl = new LinkedHashMap<>();
    private final Map<String, State> xStates = new LinkedHashMap<>();
    /**
     * States of X that mean the same as another one, which stands for all of them: returns to origin (a macro has only
     * one outcome) and references to the same state.
     */
    private final Map<State, State> standsFor = new HashMap<>();
    /** The names of the numbers in {@link #flow} that stand for guards. */
    private final Map<Integer, String> guardNames = new HashMap<>();
    /** Whether the behavior of Y is itself only a specification, which leaves something open (C2). */
    private boolean open;
    /** The transitions of groups in an abstract behavior of Y, to the gaps in {@link #flow} that stand for them. */
    private final Map<Transition, Integer> gaps = new LinkedHashMap<>();
    /** The choice segments of both behaviors. In Y, a state in a path has one number for every situation of the other paths. */
    private Segments xSegments;
    private Segments ySegments;
    /** Only when a path of X is compared with one of Y: these two (H4). */
    private Segments.Path xPath;
    private Segments.Path yPath;
    /** Where a run can be right after a transition that lies in a path. */
    private final Map<Transition, Set<Integer>> afterInPath = new HashMap<>();
    /** The flattened choice segments of Y (without those inside others), and the situation each of their numbers stands for. */
    private final Map<State, Situations> situations = new LinkedHashMap<>();
    private final Map<Integer, Situations.Situation> situationOf = new HashMap<>();
    /** Numbers of states in a segment that no run has reached so far. */
    private final Set<Integer> unreached = new HashSet<>();
    /** The guards of Y that do not always return, those of X they implement, and the numbers that stand for them. */
    private final Map<Guard, List<Guard>> yGuards = new LinkedHashMap<>();
    /** Guards that implement one of X that cannot be checked. */
    private final Set<Guard> unknownGuards = new HashSet<>();
    private final Map<Integer, Guard> guardOf = new HashMap<>();
    /**
     * Something that can interrupt this macro or guard (B24): a guard, or a timeout or cancellation of the state that
     * calls the macro.
     *
     * @param permitted whether X allows that too
     * @param restarts  whether the macro is always called again afterwards
     */
    private record Interrupter(String name, boolean permitted, boolean restarts) { }

    private List<Interrupter> interrupters = List.of();

    /**
     * A guard that is limited to certain states and may name some inside this macro or guard (B24).
     *
     * @param inX       the guards of X it implements that can interrupt here
     * @param permitted whether what X allows is not known
     */
    private record Limited(Guard guard, List<Guard> inX, boolean permitted, boolean restarts) { }

    private List<Limited> limited = List.of();
    /** The numbers that stand for an interruption after which this macro or guard is not continued. */
    private final Set<Integer> abandoned = new HashSet<>();
    /** Only when paths are compared: the check of the whole behavior. */
    private BehaviorCheck top = this;
    /** Whether something only Y has can end a segment around the compared paths. */
    private boolean interruptedAbove;
    /** The states of X that stand for all with the same meaning, by their target ("" for a return). */
    private final Map<String, State> firstOfItsKind = new HashMap<>();
    /** Numbers in {@link #flow} for "a path was just finished", where the run is in no state. */
    private final Set<Integer> between = new HashSet<>();
    private List<Edge> edges = new ArrayList<>();
    /** States of X that Y may leave out and does: optional ones and messages between merged subjects. */
    private final Set<String> leftOut = new LinkedHashSet<>();
    /** States of X that may come first in Y, because nothing in X has to come before them. */
    private final Set<String> mayComeFirst = new HashSet<>();

    BehaviorCheck(Context context, Map<String, List<Subject>> implementers, List<Exchange> xExchanges,
                  Subject xSubject, Subject ySubject, SubjectBehavior xBehavior, SubjectBehavior yBehavior) {
        this(context, implementers, xExchanges, xSubject, List.of(ySubject), xBehavior, List.of(yBehavior));
    }

    BehaviorCheck(Context context, Map<String, List<Subject>> implementers, List<Exchange> xExchanges,
                  Subject xSubject, List<Subject> parts, SubjectBehavior xBehavior, List<SubjectBehavior> yBehaviors) {
        this.parts = parts;
        this.yBehaviors = yBehaviors;
        this.context = context;
        this.implementers = implementers;
        this.xExchanges = xExchanges;
        this.xSubject = xSubject;
        this.ySubject = parts.getFirst();
        this.xBehavior = xBehavior;
        this.yBehavior = yBehaviors.getFirst();
    }

    /** Compares one path of a choice segment of X with the one of Y that implements it. */
    private BehaviorCheck(BehaviorCheck whole, Segments.Path xPath, Segments.Path yPath, Subject part) {
        this(whole.context, whole.implementers, whole.xExchanges, whole.xSubject, part, whole.xBehavior, whole.yBehavior);
        this.xPath = xPath;
        this.yPath = yPath;
        this.top = whole.top;
    }

    /** The states of a behavior, including those inside groups and segments. */
    static List<State> states(SubjectBehavior behavior) {
        Set<State> result = new LinkedHashSet<>();
        List<State> todo = new ArrayList<>(behavior.states());
        while (!todo.isEmpty()) {
            State s = todo.removeFirst();
            if (result.add(s)) todo.addAll(s.innerStates());
        }
        return List.copyOf(result);
    }

    void run() {
        List<String> pair = new ArrayList<>(List.of(xSubject.iri(), ySubject.iri(), xBehavior.iri(), yBehavior.iri()));
        interrupters.forEach(i -> pair.add(i.name() + i.permitted() + i.restarts()));
        limited.forEach(l -> pair.add(l.guard().behavior().iri() + l.permitted() + l.restarts() + l.inX().stream().map(x -> x.behavior().iri()).toList()));
        if (!context.compared.add(pair)) return;
        boolean supported = isSupported(xBehavior, true);
        if (!readY() || !supported || !readX()) return;
        if (!Context.isProvided(xBehavior) && !Context.isProvided(yBehavior) && !readGuards()) return;
        readInterrupters();
        if (open) readGaps();
        checkRules();
        checkSegments();
    }

    private void checkRules() {
        checkStates();
        checkMergedStates();
        contractLeftOut();
        checkExits();
        checkFinalizedStates();
        checkTriggers();
        checkPrecedences();
        checkGroupOrigins();
        checkFinalTransitions();
        checkFlowRestrictors();
        checkReachability();
        checkMacros();
    }

    // ---------------------------------------------------------------- several subjects of Y for one of X

    /** Compares a behavior of X with what several subjects of Y do together (S11). */
    void runTogether(List<Exchange> yExchanges) {
        boolean supported = isSupported(xBehavior, true);
        for (int p = 0; p < parts.size(); p++) supported &= isSupportedPart(parts.get(p), yBehaviors.get(p));
        for (SubjectBehavior b : yBehaviors) {
            if (!isOpen(b)) continue;
            context.notSupported(false, b, "The behavior of " + Names.quoted(xSubject) + " is split up over " + who() + ", but "
                    + Names.quoted(b) + " leaves something open itself. This is not supported yet.");
            supported = false;
        }
        if (supported) checkSegmentsTogether();
        for (SubjectBehavior b : java.util.stream.Stream.concat(java.util.stream.Stream.of(xBehavior), yBehaviors.stream()).toList()) {
            if (Segments.of(b).isEmpty()) continue;
            context.notSupported(b == xBehavior, b, "The behavior of " + Names.quoted(xSubject) + " is split up over " + who() + ", but "
                    + Names.quoted(b) + " uses choice segments. This is not supported yet.");
            supported = false;
        }
        if (!supported || !readY() || !readX()) return;
        for (int p = 0; p < parts.size(); p++) {
            new AdditionalGuards(context, xSubject, xBehavior, List.of()).check(yBehaviors.get(p), guards(parts.get(p), yBehaviors.get(p), false));
        }
        checkStates();
        checkMergedStates();
        contractLeftOut();
        checkExits();
        checkFinalizedStates();
        checkFinalTransitions();
        checkMacros();
        new JointCheck(context, this, new JointRuns.Parts() {
            @Override public List<Subject> subjects() { return parts; }
            @Override public State state(int number) { return yStates.get(number); }
            @Override public int part(int number) { return partOf.get(number); }
            @Override public int initial(int part) { return number.get(yBehaviors.get(part).initialState().orElseThrow()); }
            @Override public List<Transition> exits(int number) { return BehaviorCheck.this.exits(number); }
            @Override public int target(Transition t) { return targetOf(t); }
            @Override public boolean matters(int number) { return impl.values().stream().anyMatch(ys -> ys.contains(number)); }
            @Override public List<Exchange> exchanges() { return yExchanges; }

            @Override public boolean fits(PassElement sent, PassElement expected) {
                return sent == null || expected == null || context.messages.match(sent, expected) == Messages.Match.YES;
            }

            @Override public boolean isInSpecification(Transition receive) {
                return xBehavior.transitions().stream().anyMatch(x -> implementsTransition(receive, x))
                        || xExchanges.stream().anyMatch(e -> e.receiver().iri().equals(xSubject.iri()) && e.message() != null
                        && receive.messageType().filter(m -> context.messages.match(m, e.message()) == Messages.Match.YES).isPresent());
            }
        }).run();
    }

    /** Whether everything that the parts tell each other is visible in their behaviors. */
    private boolean isSupportedPart(Subject part, SubjectBehavior behavior) {
        String who = "The behavior of " + Names.quoted(xSubject) + " was not checked: ";
        if (!part.related(StandardPass.hasInputPoolConstraint).isEmpty()) {
            context.notSupported(false, part, who + Names.quoted(part) + " limits its input pool.");
            return false;
        }
        for (SubjectBehavior b : Guard.of(part, context.y)) {
            if (isSupported(b, false) && Guard.read(b).alwaysReturns() && !talksToOthers(b, part)) continue;
            context.notSupported(false, b, who + "the guard " + Names.quoted(b) + " of " + Names.quoted(part)
                    + ", which is only a part of it, can change what the parts do together.");
            return false;
        }
        for (State s : states(behavior)) {
            if (s.macroBehavior().filter(m -> talksToOthers(m, part)).isEmpty()) continue;
            context.notSupported(false, s, who + "the macro that " + Names.quoted(s) + " calls exchanges messages with another part of it.");
            return false;
        }
        return true;
    }

    private boolean talksToOthers(SubjectBehavior b, Subject part) {
        return b.transitions().stream().map(Transition::partner).flatMap(Optional::stream)
                .anyMatch(s -> parts.stream().anyMatch(p -> !p.equals(part) && (p.equals(s) || Groups.content(s).contains(p))))
                || states(b).stream().map(State::macroBehavior).flatMap(Optional::stream).filter(m -> !m.equals(b))
                .anyMatch(m -> m.transitions().stream().anyMatch(t -> t.partner().filter(p -> !p.equals(part) && parts.contains(p)).isPresent()));
    }

    /** The subjects of Y, for texts. */
    String who() {
        return String.join(", ", parts.stream().map(Names::quoted).toList());
    }

    Map<String, State> xStates() {
        return xStates;
    }

    List<Edge> edges() {
        return edges;
    }

    int number(State y) {
        return number.get(y);
    }

    boolean mayComeFirst(State x) {
        return mayComeFirst.contains(x.iri());
    }

    private State state(int node) {
        return yStates.get(node);
    }

    /** The states of Y with these numbers. */
    private Set<State> states(Set<Integer> ys) {
        Set<State> result = new LinkedHashSet<>();
        ys.forEach(y -> result.add(state(y)));
        return result;
    }

    // ---------------------------------------------------------------- reading

    private boolean isSupported(SubjectBehavior behavior, boolean spec) {
        boolean guard = Guard.isGuard(behavior);
        Set<String> kinds = new TreeSet<>();
        for (State s : states(behavior)) {
            switch (s.kind()) {
                case CHOICE_SEGMENT, CHOICE_SEGMENT_PATH -> {
                    if (guard) kinds.add("choice segments in a guard");
                }
                case REFERENCE -> {
                    if (!guard) kinds.add("state references");
                    else if (s.referencedState().isEmpty()) kinds.add("references to a state that is not available");
                    else if (!s.outgoingTransitions().isEmpty()) kinds.add("state references with exits");
                }
                case RETURN_TO_ORIGIN -> {
                    if (!Context.isProvided(behavior)) kinds.add("a return to origin outside of a macro or guard");
                }
                case PLACEHOLDER -> {
                    if (!spec && guard) kinds.add("placeholders in a guard of the implementing model");
                }
                default -> { }
            }
        }
        Set<State> own = new HashSet<>(states(behavior));
        for (State s : states(behavior)) {
            if (s.kind() == State.Kind.GROUP && Segments.within(s).contains(s)) {
                context.notSupported(spec, s, "The group " + Names.quoted(s) + " contains itself.");
                return false;
            }
        }
        Set<Transition> transitions = new LinkedHashSet<>(behavior.transitions());
        for (State s : states(behavior)) {
            for (Transition t : s.outgoingTransitions()) {
                if (t.source().filter(s::equals).isEmpty()) {
                    context.notSupported(spec, t, "The transition " + Names.quoted(t) + " has more than one origin.");
                    return false;
                }
                transitions.add(t);
            }
        }
        for (Transition t : transitions) {
            if (t.source().isEmpty() || t.target().isEmpty()) {
                context.notSupported(spec, t, "The transition " + Names.quoted(t) + " has no origin or no target.");
                return false;
            }
            if (!own.contains(t.source().get()) || !own.contains(t.target().get())) {
                context.notSupported(spec, t, "The transition " + Names.quoted(t) + " leaves its behavior.");
                return false;
            }
            if (!spec && guard && isLoose(t)) kinds.add("trigger, precedence or group transitions in a guard of the implementing model");
        }
        if ((guard ? Guard.first(behavior) : behavior.initialState()).isEmpty() && (guard || !spec && !isOpen(behavior))) {
            context.notSupported(spec, behavior, "The behavior " + Names.quoted(behavior) + " has no initial state.");
            return false;
        }
        Segments segments = Segments.of(behavior);
        boolean open = !guard && (spec || isOpen(behavior));
        if (!spec && open && !segments.isEmpty()) {
            boolean unclear = states(behavior).stream().anyMatch(s -> s.kind() == State.Kind.PLACEHOLDER && segments.pathOf(s) != null)
                    || behavior.transitions().stream().filter(BehaviorCheck::isOfGroup).anyMatch(t -> java.util.stream.Stream.concat(
                    members(t.source().orElseThrow()).stream(), members(t.target().orElseThrow()).stream())
                    .anyMatch(s -> s.kind() == State.Kind.CHOICE_SEGMENT || segments.pathOf(s) != null));
            if (unclear) kinds.add("choice segments with placeholders or transitions of groups");
        }
        if (spec) {
            for (Transition t : behavior.transitions()) {
                if (t.alpsType() == AlpsType.FLOW_RESTRICTOR && segments.isInside(t)
                        && segments.pathOf(t.source().orElseThrow()) != segments.pathOf(t.target().orElseThrow())) {
                    kinds.add("flow restrictors between a path of a choice segment and other states");
                }
            }
        }
        List<Segments.Problem> problems = segments.problems().stream().filter(p -> !open || !p.incomplete()).toList();
        for (Segments.Problem p : problems) {
            context.add("H6", spec ? Severity.SPECIFICATION_ERROR : Severity.ERROR, spec ? p.element() : null, spec ? null : p.element(), p.message());
        }
        if (!problems.isEmpty()) return false;
        if (kinds.isEmpty()) return true;
        context.notSupported(spec, behavior, "The behavior " + Names.quoted(behavior) + " uses " + String.join(", ", kinds)
                + ", which are not supported yet. Its behavior rules were not checked.");
        return false;
    }

    /** Whether a transition only says that something comes some time later or before. */
    private static boolean isLoose(Transition t) {
        return isOfGroup(t) || t.alpsType() == AlpsType.TRIGGER || t.alpsType() == AlpsType.PRECEDENCE;
    }

    /**
     * Whether a transition begins or ends at a group. It demands all members, so a way through one of them alone is not
     * what Y draws. Every other transition is taken as it is drawn (C2).
     */
    private static boolean isOfGroup(Transition t) {
        return isFlow(t) && (t.source().filter(s -> s.kind() == State.Kind.GROUP).isPresent()
                || t.target().filter(s -> s.kind() == State.Kind.GROUP).isPresent());
    }

    /** Whether a behavior of Y is only a specification itself. */
    private boolean isOpen(SubjectBehavior b) {
        return parts.get(yBehaviors.indexOf(b)).isAbstract() || b.transitions().stream().anyMatch(BehaviorCheck::isLoose)
                || states(b).stream().anyMatch(s -> s.kind() == State.Kind.PLACEHOLDER);
    }

    /**
     * Adds what a behavior of Y leaves open: transitions of groups, placeholders, states where it does not say how to go on,
     * and a start that is not given.
     */
    private void readGaps() {
        int count = yStates.size();
        Set<Integer> entered = new HashSet<>();
        for (int y = 0; y < count; y++) entered.addAll(flow.next(y));
        for (Transition t : gaps.keySet()) {
            int gap = addGap(t.source().orElseThrow());
            gaps.put(t, gap);
            for (State s : members(t.source().orElseThrow())) flow.addTransition(number.get(s), gap);
            for (int target : targetsOf(t)) {
                flow.addTransition(gap, target);
                entered.add(target);
            }
        }
        for (int y = 0; y < count; y++) {
            State s = state(y);
            if (isPartOfSegment(y) || guardNames.containsKey(y)) {
                entered.add(y);
                continue;
            }
            if (s.kind() == State.Kind.PLACEHOLDER
                    || exits(y).isEmpty() && !s.isEndState() && !isReturn(s) && s.kind() != State.Kind.REFERENCE) flow.setGap(y);
        }
        if (flow.initial < 0) {
            flow.initial = addGap(state(0));
            for (int y = 0; y < count; y++) if (!entered.contains(y)) flow.addTransition(flow.initial, y);
            // A choice segment that nothing leads to can come first too.
            for (State segment : situations.keySet()) {
                int n = number.get(segment);
                boolean comes = false;
                for (int y = 0; y < count; y++) comes |= flow.next(y).contains(n);
                if (!comes) flow.addTransition(flow.initial, n);
            }
        }
        context.add("C2", Severity.NOTE, null, yBehavior, "The behavior " + Names.quoted(yBehavior) + " is a specification itself. What it leaves open"
                + " is no error; the rules of " + Names.quoted(context.x) + " stay in force for the models that implement it.");
    }

    private boolean isPartOfSegment(int y) {
        return situationOf.containsKey(y) || unreached.contains(y);
    }

    private int addGap(State near) {
        int gap = flow.addState(false);
        flow.setGap(gap);
        yStates.add(near);
        guardNames.put(gap, "...");
        return gap;
    }

    /**
     * The two paths are read like small behaviors of their own; reaching the path itself again is their end.
     *
     * @param interrupted whether something only Y has can end the segment before this path is finished
     */
    private boolean readPath(boolean open, boolean interrupted) {
        this.open = open;
        xSegments = Segments.of(xBehavior);
        ySegments = Segments.of(yBehavior);
        List<State> own = new ArrayList<>(yPath.inner());
        own.add(yPath.state());
        for (State s : own) {
            if (s.kind() == State.Kind.GROUP) continue;
            number.put(s, flow.addState(s.equals(yPath.state())));
            partOf.put(yStates.size(), 0);
            yStates.add(s);
        }
        int count = yStates.size();
        for (int from = 0; from < count; from++) {
            if (state(from).kind() == State.Kind.CHOICE_SEGMENT) {
                if (!readSegment(state(from), 0)) return false;
                continue;
            }
            for (Transition t : exits(from)) flow.addTransition(from, targetOf(t));
        }
        flow.initial = number.get(yPath.first());
        mayComeFirst.add(xPath.first().iri());
        return readJumps(interrupted) && readX();
    }

    private boolean liesIn(State s, Segments.Path path) {
        return ySegments.pathsAround(s).stream().anyMatch(p -> p.state().equals(path.state()));
    }

    /** Adds what the guards of the whole behavior do to this path. */
    private boolean readJumps(boolean interrupted) {
        // Jumps into this path from where none of its states was before.
        Set<Integer> before = new HashSet<>();
        List<Integer> todo = new ArrayList<>(List.of(top.flow.initial));
        while (!todo.isEmpty()) {
            int n = todo.removeLast();
            boolean guard = top.guardNames.containsKey(n);
            if (top.flow.isPermitted(n) || !guard && !top.between.contains(n) && liesIn(top.state(n), yPath) || !before.add(n)) continue;
            todo.addAll(top.flow.next(n));
        }
        int root = -1;
        for (Guard g : top.yGuards.keySet()) {
            List<State> jumps = g.jumps().stream().filter(s -> liesIn(s, yPath)).toList();
            if (jumps.isEmpty()) continue;
            if (before.stream().anyMatch(n -> g.equals(top.guardOf.get(n)))) {
                if (root < 0) {
                    root = flow.addState(false);
                    yStates.add(yPath.first());
                    guardNames.put(root, "...");
                    flow.addTransition(root, flow.initial);
                    flow.initial = root;
                }
                if (!addInterruption(root, "guard " + Names.of(g.behavior()), jumps)) return false;
            }
            if (!top.guards(g, top.number.get(yPath.first())) || top.isPermitted(g, top.number.get(yPath.first()))) continue;
            if (!forEveryPlace(y -> addInterruption(y, "guard " + Names.of(g.behavior()), jumps))) return false;
        }
        // The segment must be entered again (H10), so the path starts again, unless it need not start.
        if (!interrupted || yPath.optionalToEnd()) return true;
        String name = "timeout or guard at " + Names.of(ySegments.segmentOf(ySegments.pathOf(yPath.state())));
        return forEveryPlace(y -> {
            if (state(y).equals(yPath.state())) return true;
            int n = yStates.size();
            if (!addInterruption(y, name, List.of(yPath.first()))) return false;
            if (yPath.optionalToStart()) flow.addTransition(n, number.get(yPath.state()));
            return true;
        });
    }

    /** Runs {@code action} for every number a run can be at, including those it adds, until it returns false. */
    private boolean forEveryPlace(Predicate<Integer> action) {
        Set<Integer> done = new HashSet<>();
        for (boolean more = true; more; ) {
            more = false;
            for (int y = 0; y < yStates.size(); y++) {
                if (guardNames.containsKey(y) || unreached.contains(y) || !done.add(y)) continue;
                if (!action.test(y)) return false;
                more = true;
            }
        }
        return true;
    }

    private boolean addInterruption(int y, String name, List<State> jumps) {
        int n = flow.addGuard(y, false, false);
        yStates.add(state(y));
        guardNames.put(n, name);
        for (State s : jumps) {
            int to = jump(y, s);
            if (to < 0) return false;
            flow.addTransition(n, to);
        }
        return true;
    }

    /** The number where a run is after a jump from {@code y} to a state; -1 if there are too many situations. */
    private int jump(int y, State target) {
        State segment = null;
        for (Segments.Path p : ySegments.pathsAround(target)) {
            if (yPath != null && p.state().equals(yPath.state())) break;
            segment = ySegments.segmentOf(p);
        }
        if (segment == null) return number.get(target);
        Situations s = situations.get(segment);
        Situations.Situation now = situationOf.get(y);
        int to = number(s, s.jump(s.known.getOrDefault(now, -1) == y ? now : null, target));
        return readSituations(s) ? to : -1;
    }

    /**
     * Rule H1: adds all runs through a choice segment of Y. A number stands for the state the run entered last together
     * with where all paths are.
     */
    private boolean readSegment(State segment, int part) {
        Situations s = new Situations(ySegments, segment, part);
        situations.put(segment, s);
        // A specification need not say what comes after the segment.
        if (open && yPath == null && Situations.exits(segment).isEmpty() && !segment.isEndState()) s.gap = addGap(segment);
        Situations.Situation start = s.start();
        s.known.put(start, number.get(segment));
        situationOf.put(number.get(segment), start);
        s.todo.add(start);
        if (!readSituations(s)) return false;
        for (State inner : Segments.within(segment)) {
            if (inner.kind() == State.Kind.GROUP || inner.kind() == State.Kind.CHOICE_SEGMENT_PATH || number.containsKey(inner)) continue;
            unreached.add(yStates.size());
            number.put(inner, flow.addState(false));
            partOf.put(yStates.size(), part);
            yStates.add(inner);
        }
        return true;
    }

    private int number(Situations s, Situations.Situation situation) {
        Integer known = s.known.get(situation);
        if (known != null) return known;
        State entered = situation.entered();
        Integer first = entered == null ? null : number.get(entered);
        int result;
        if (first != null && unreached.remove(first)) {
            result = first;
        } else {
            result = flow.addState(false);
            yStates.add(entered == null ? s.segment : entered);
            partOf.put(result, s.part);
            if (entered == null) between.add(result);
            else number.putIfAbsent(entered, result);
            if (!xStates.isEmpty()) addImplementing(result); // X was read before
        }
        s.known.put(situation, result);
        situationOf.put(result, situation);
        s.todo.add(situation);
        return result;
    }

    private boolean readSituations(Situations s) {
        List<Transition> leaving = Situations.exits(s.segment);
        while (!s.todo.isEmpty()) {
            Situations.Situation now = s.todo.removeFirst();
            int from = s.known.get(now);
            if (s.known.size() > MAX_SITUATIONS) {
                context.notSupported(false, s.segment, "There are too many ways through the choice segment " + Names.quoted(s.segment)
                        + " to check them all. The behavior rules of " + Names.quoted(yBehavior) + " were not checked.");
                return false;
            }
            for (Situations.Step step : s.steps(now)) {
                int to = number(s, step.to());
                flow.addTransition(from, to);
                if (step.by() != null) afterInPath.computeIfAbsent(step.by(), k -> new TreeSet<>()).add(to);
            }
            boolean canLeave = s.canLeave(now);
            if (canLeave && (s.segment.isEndState() || yPath != null && leaving.isEmpty())) flow.setEnd(from);
            if (canLeave && s.gap >= 0) flow.addTransition(from, s.gap);
            for (Transition t : leaving) {
                if (!canLeave && !Situations.isAnytime(t)) continue;
                Integer to = number.get(t.target().orElseThrow());
                if (to == null) {
                    context.notSupported(false, t, "The transition " + Names.quoted(t) + " leaves its behavior.");
                    return false;
                }
                flow.addTransition(from, to);
            }
        }
        return true;
    }

    private boolean readY() {
        ySegments = Segments.of(yBehavior);
        open = yBehaviors.size() == 1 && isOpen(yBehavior);
        for (int p = 0; p < parts.size(); p++) {
            if (!isSupported(yBehaviors.get(p), false)) return false;
            for (State s : states(yBehaviors.get(p))) {
                if (s.kind() == State.Kind.GROUP || ySegments.pathOf(s) != null) continue;
                number.put(s, flow.addState(s.isEndState() && s.kind() != State.Kind.CHOICE_SEGMENT || isReturn(s) || s.kind() == State.Kind.REFERENCE));
                partOf.put(yStates.size(), p);
                yStates.add(s);
            }
        }
        int count = yStates.size();
        for (int from = 0; from < count; from++) {
            if (state(from).kind() == State.Kind.CHOICE_SEGMENT) {
                if (!readSegment(state(from), partOf.get(from))) return false;
                continue;
            }
            for (Transition t : exits(from)) {
                if (isOfGroup(t)) {
                    if (members(t.source().orElseThrow()).stream().allMatch(number::containsKey)
                            && members(t.target().orElseThrow()).stream().allMatch(number::containsKey)) {
                        gaps.put(t, -1);
                        continue;
                    }
                    context.notSupported(false, t, "The transition " + Names.quoted(t) + " leaves its behavior.");
                    return false;
                }
                Integer to = number.get(t.target().orElseThrow());
                if (to == null) {
                    context.notSupported(false, t, "The transition " + Names.quoted(t) + " leaves its behavior.");
                    return false;
                }
                flow.addTransition(from, to);
            }
        }
        flow.initial = number.getOrDefault((Guard.isGuard(yBehavior) ? Guard.first(yBehavior) : yBehavior.initialState()).orElse(null), -1);
        return flow.initial >= 0 || open && !yStates.isEmpty();
    }

    static boolean isFlow(Transition t) {
        return t.alpsType() != AlpsType.ADVICE && t.alpsType() != AlpsType.FLOW_RESTRICTOR;
    }

    private List<Transition> exits(int y) {
        if (guardNames.containsKey(y) || between.contains(y) || yPath != null && state(y).equals(yPath.state())) return List.of();
        List<Transition> own = state(y).outgoingTransitions().stream().filter(BehaviorCheck::isFlow).toList();
        List<Transition> ofGroups = !open ? List.of() : yTransitions().filter(BehaviorCheck::isFlow)
                .filter(t -> t.source().filter(s -> s.kind() == State.Kind.GROUP && members(s).contains(state(y))).isPresent()).toList();
        return ofGroups.isEmpty() ? own : java.util.stream.Stream.concat(own.stream(), ofGroups.stream()).distinct().toList();
    }

    private List<Integer> targetsOf(Transition t) {
        return members(t.target().orElseThrow()).stream().map(number::get).toList();
    }

    /** Where a run can be right after a transition of Y: in its target, or in the gap before it. */
    private Set<Integer> after(Transition t) {
        if (isFlattened(t.source().orElseThrow())) return afterInPath.getOrDefault(t, Set.of());
        Integer gap = gaps.get(t);
        return Set.of(gap != null ? gap : targetOf(t));
    }

    /** A state and the one that its transition leads to, as an example run. The end of a path has no number, and a group can be empty. */
    private List<Integer> step(int y, Transition t) {
        List<Integer> result = new ArrayList<>(List.of(y));
        List<State> targets = members(t.target().orElseThrow());
        if (targets.isEmpty()) return result;
        State target = targets.getFirst();
        if (number.containsKey(target)) result.add(number.get(target));
        else numbersOf(Set.of(target)).stream().findFirst().ifPresent(result::add);
        return result;
    }

    /** Whether a state lies in a flattened segment, so that it has several numbers. */
    private boolean isFlattened(State s) {
        Segments.Path path = ySegments.pathOf(s);
        return path != null && (yPath == null || !path.state().equals(yPath.state()));
    }

    /** One number for each of the states with these numbers. */
    private List<Integer> onePerState(Set<Integer> ys) {
        Set<State> seen = new HashSet<>();
        return ys.stream().filter(y -> seen.add(state(y))).toList();
    }

    private boolean isSame(int a, int b) {
        return a == b || !guardNames.containsKey(a) && !guardNames.containsKey(b) && !between.contains(a) && !between.contains(b)
                && state(a).equals(state(b));
    }

    private int targetOf(Transition t) {
        return number.get(t.target().orElseThrow());
    }

    private static boolean isReturn(State s) {
        return s.kind() == State.Kind.RETURN_TO_ORIGIN;
    }

    /** The states an end of a transition of X stands for. */
    private List<State> ends(State s) {
        return members(s).stream().map(m -> standsFor.getOrDefault(m, m)).distinct().toList();
    }

    /** Adds a number to the states of X that its state implements. */
    private void addImplementing(int y) {
        State s = state(y);
        if (between.contains(y) || guardNames.containsKey(y)) return;
        if (isReturn(s)) {
            if (firstOfItsKind.containsKey("")) impl.get(firstOfItsKind.get("").iri()).add(y);
        } else if (s.kind() == State.Kind.REFERENCE) {
            for (String iri : Context.implemented(s.referencedState().orElseThrow())) {
                if (firstOfItsKind.containsKey(iri)) impl.get(firstOfItsKind.get(iri).iri()).add(y);
            }
        } else {
            for (String iri : Context.implemented(s)) {
                if (impl.containsKey(iri) && !firstOfItsKind.containsValue(xStates.get(iri))) impl.get(iri).add(y);
            }
        }
    }

    private boolean readX() {
        Map<String, State> first = firstOfItsKind;
        if (xPath == null) xSegments = Segments.of(xBehavior);
        List<State> own = new ArrayList<>(states(xBehavior));
        if (xPath == null) own.removeIf(s -> xSegments.pathOf(s) != null);
        else own.removeIf(s -> !xPath.contains(s));
        for (State s : own) {
            if (isReturn(s) || s.kind() == State.Kind.REFERENCE) {
                State same = first.putIfAbsent(isReturn(s) ? "" : s.referencedState().orElseThrow().iri(), s);
                if (same != null) {
                    standsFor.put(s, same);
                    continue;
                }
            }
            xStates.put(s.iri(), s);
            impl.put(s.iri(), new TreeSet<>());
        }
        for (int y = 0; y < yStates.size(); y++) addImplementing(y);
        List<Transition> transitions = xPath == null ? xBehavior.transitions().stream().filter(t -> !xSegments.isInside(t)).toList()
                : xBehavior.transitions().stream().filter(t -> t.source().filter(xPath.inner()::contains).isPresent()
                && t.target().filter(xPath::contains).isPresent()).toList();
        for (Transition t : transitions) {
            State from = t.source().orElseThrow();
            State to = t.target().orElseThrow();
            Edge e = new Edge(t, t.alpsType(), ends(from), ends(to),
                    from.kind() == State.Kind.GROUP, to.kind() == State.Kind.GROUP);
            if (e.origins().size() > MAX_GROUP || e.targets().size() > MAX_GROUP) {
                context.notSupported(true, t, "The group at " + Names.quoted(t) + " has more than " + MAX_GROUP + " states.");
                return false;
            }
            if (e.type() == AlpsType.FINALIZED && (e.fromGroup() || e.toGroup())) {
                context.add("B13", Severity.SPECIFICATION_ERROR, t, null, "The final transition " + Names.quoted(t)
                        + " begins or ends at a group, which cannot be fulfilled.");
                continue;
            }
            edges.add(e);
        }
        for (State x : own) if (x.kind() == State.Kind.PLACEHOLDER && impl.get(x.iri()).isEmpty()) findPlaceholder(x);
        return true;
    }

    /**
     * A placeholder is a state like any other, only that any state can stand for it. So Y need not name it: it is where the
     * transitions of Y begin that implement its exits, and if none of them can be reached, the state that a transition to it leads
     * to. Without any rule for the placeholder itself nothing is looked for, as every way to go on is fine then.
     */
    private void findPlaceholder(State x) {
        boolean matters = edges.stream().anyMatch(e -> e.type() != AlpsType.ADVICE && e.origins().contains(x)
                || e.type() == AlpsType.FLOW_RESTRICTOR && e.targets().contains(x));
        if (!matters) return;
        Set<State> found = new LinkedHashSet<>();
        flowsAt(x, true).forEach(t -> found.addAll(members(t.source().orElseThrow())));
        Set<State> exits = Set.copyOf(found);
        for (Transition t : flowsAt(x, false)) {
            for (State target : members(t.target().orElseThrow())) {
                // Several subjects can hand over to each other, so any exit counts there.
                boolean reached = parts.size() > 1 ? !exits.isEmpty()
                        : states(flow.reachable(numbersOf(Set.of(target)))).stream().anyMatch(exits::contains);
                if (!reached) found.add(target);
            }
        }
        impl.get(x.iri()).addAll(numbersOf(found));
    }

    /** All numbers of these states; inside choice segments a state has several. */
    private Set<Integer> numbersOf(Set<State> ys) {
        Set<Integer> result = new TreeSet<>();
        for (int y = 0; y < yStates.size(); y++) {
            if (ys.contains(state(y)) && !between.contains(y) && !guardNames.containsKey(y)) result.add(y);
        }
        return result;
    }

    /** The transitions of Y that implement those of X from or to a state. */
    private List<Transition> flowsAt(State x, boolean from) {
        List<Transition> rules = edges.stream().filter(e -> isFlow(e.transition()) && e.type() != AlpsType.ADVICE)
                .filter(e -> (from ? e.origins() : e.targets()).contains(x)).map(Edge::transition).toList();
        return yTransitions().filter(t -> isFlow(t) && rules.stream().anyMatch(r -> implementsTransition(t, r))).toList();
    }

    // ---------------------------------------------------------------- guards

    /** The guards of a subject that can be checked. Those of X are reported here only once, with their subject. */
    private List<Guard> guards(Subject subject, SubjectBehavior guarded, boolean spec) {
        List<Guard> result = new ArrayList<>();
        for (SubjectBehavior b : Guard.of(subject, spec ? context.x : context.y)) {
            if (!isSupported(b, spec)) continue;
            Guard g = Guard.read(b);
            if (!g.behavior().guardedBehaviors().isEmpty() && !g.behavior().guardedBehaviors().contains(guarded) && g.whole()) {
                context.notSupported(spec, b, "The guard " + Names.quoted(b) + " guards another behavior than "
                        + Names.quoted(guarded) + ", which is not supported yet.");
                continue;
            }
            List<String> wrong = new ArrayList<>();
            g = Segments.of(guarded).withInside(g, wrong);
            for (String w : wrong) {
                context.add("H7", spec ? Severity.SPECIFICATION_ERROR : Severity.ERROR, spec ? b : null, spec ? null : b,
                        "The guard " + Names.quoted(b) + " " + w + ".");
            }
            if (g == null) continue;
            Optional<State> outside = g.jumps().stream().filter(s -> !s.behavior().equals(Optional.of(guarded))).findFirst();
            if (outside.isPresent()) {
                context.notSupported(spec, b, "The guard " + Names.quoted(b) + " continues in " + Names.quoted(outside.get())
                        + ", which is not a state of " + Names.quoted(guarded) + ". This is not supported yet.");
                continue;
            }
            result.add(g);
        }
        return result;
    }

    /** Rules B20 and B22: adds what guards can do to the runs, and compares guards that implement one of X. */
    private boolean readGuards() {
        List<Guard> xGuards = guards(xSubject, xBehavior, true);
        List<Guard> all = guards(ySubject, yBehavior, false);
        Set<String> readable = new HashSet<>();
        xGuards.forEach(g -> readable.add(g.behavior().iri()));
        for (Guard g : all) {
            if (g.alwaysReturns()) continue;
            Set<String> links = context.implementedProvided(g.behavior());
            // What a guard of X that cannot be checked allows is not known; that it is not checked is reported.
            if (Guard.of(xSubject, context.x).stream().anyMatch(b -> links.contains(b.iri()) && !readable.contains(b.iri()))) unknownGuards.add(g);
            yGuards.put(g, xGuards.stream().filter(x -> links.contains(x.behavior().iri())).toList());
        }
        new AdditionalGuards(context, xSubject, xBehavior, xGuards).check(yBehavior, all);
        // A jump into a choice segment can add new situations, which are guarded too.
        boolean complete = forEveryPlace(y -> {
            for (Guard g : yGuards.keySet()) {
                if (!guards(g, y)) continue;
                int n = flow.addGuard(y, g.ends(), isPermitted(g, y));
                yStates.add(g.first());
                guardNames.put(n, "guard " + Names.of(g.behavior()));
                guardOf.put(n, g);
                for (State t : g.jumps()) {
                    int to = jump(y, t);
                    if (to < 0) return false;
                    flow.addTransition(n, to);
                }
                if (!g.ends() && g.jumps().isEmpty()) flow.addTransition(n, n); // it never comes back
            }
            return true;
        });
        if (!complete) return false;
        for (Guard x : xGuards) checkGuard(x, all);
        checkOrder(xGuards, all);
        return true;
    }

    /** Rule B24: adds the guards that can interrupt this macro or guard. */
    private void readInterrupters() {
        if (interrupters.isEmpty() && limited.isEmpty()) return;
        List<Limited> here = new ArrayList<>();
        for (Limited l : limited) {
            List<String> wrong = new ArrayList<>();
            Guard g = Segments.of(yBehavior).withInside(l.guard(), wrong);
            wrong.forEach(w -> context.error("H7", null, l.guard().behavior(), "The guard " + Names.quoted(l.guard().behavior()) + " " + w + "."));
            if (g != null) here.add(new Limited(g, l.inX(), l.permitted(), l.restarts()));
        }
        forEveryPlace(y -> {
            if (isReturn(state(y)) || state(y).kind() == State.Kind.REFERENCE) return true;
            List<Interrupter> all = new ArrayList<>(interrupters);
            for (Limited l : here) {
                if (!l.guard().states().contains(state(y))) continue;
                all.add(new Interrupter("guard " + Names.of(l.guard().behavior()),
                        l.permitted() || l.inX().stream().anyMatch(x -> isGuardedInX(x, y)), l.restarts()));
            }
            for (Interrupter i : all) {
                int n = flow.addGuard(y, !i.restarts(), i.permitted());
                yStates.add(state(y));
                guardNames.put(n, i.name());
                if (i.restarts()) flow.addTransition(n, flow.initial);
                else abandoned.add(n);
            }
            return true;
        });
    }

    /** What can interrupt a macro called in a state: every guard that can interrupt this state. */
    private List<Interrupter> interruptersOf(State y) {
        Map<String, List<Integer>> nodes = new LinkedHashMap<>();
        for (int n = 0; n < yStates.size(); n++) {
            if (guardNames.containsKey(n) || unreached.contains(n) || !state(n).equals(y)) continue;
            for (int next : flow.next(n)) {
                if (guardNames.containsKey(next) && !flow.isGap(next)) nodes.computeIfAbsent(guardNames.get(next), k -> new ArrayList<>()).add(next);
            }
        }
        List<Interrupter> result = new ArrayList<>();
        nodes.forEach((name, all) -> result.add(new Interrupter(name, all.stream().allMatch(flow::isPermitted), comesBack(all, y))));
        return result;
    }

    /** A timeout or cancellation of the state that calls a macro ends the macro too, unless X has it as well. */
    private List<Interrupter> timeoutsOf(State x, State y) {
        List<Interrupter> result = new ArrayList<>();
        for (Transition t : Situations.exits(y)) {
            if (!Situations.isAnytime(t)) continue;
            boolean permitted = Situations.exits(x).stream().anyMatch(e -> Situations.isAnytime(e) && implementsTransition(t, e));
            result.add(new Interrupter("transition " + Names.of(t), permitted, comesBack(after(t), y)));
        }
        return result;
    }

    /** Whether a run always enters a state again after each of these numbers. */
    private boolean comesBack(java.util.Collection<Integer> from, State y) {
        Predicate<Flow.Step> again = s -> !guardNames.containsKey(s.state()) && state(s.state()).equals(y);
        return from.stream().allMatch(n -> flow.obligation(n, 0, (s, m) -> 0, again.negate(), again) == null);
    }

    /** The guards that may name states inside a macro called in this state. */
    private List<Limited> limitedIn(State y) {
        if (Context.isProvided(yBehavior)) return limited.stream().map(l -> new Limited(l.guard(), l.inX(), l.permitted(), false)).toList();
        return yGuards.keySet().stream().filter(g -> !g.whole()).map(g -> new Limited(g, yGuards.get(g), unknownGuards.contains(g),
                !g.ends() && g.jumps().stream().allMatch(t -> t.equals(y) || number.containsKey(t) && comesBack(List.of(number.get(t)), y)))).toList();
    }

    /** The guards limited to certain states that can interrupt a guard of Y in these states. */
    private List<Limited> limitedIn(Guard x, Guard y) {
        List<Limited> result = new ArrayList<>();
        for (Guard other : yGuards.keySet()) {
            if (other.equals(y) || !other.isLimitedTo(y.behavior())) continue;
            Optional<Boolean> above = other.isAbove(y, context.y);
            if (above.isPresent() && !above.get()) continue;
            if (above.isEmpty() || yGuards.get(other).stream().anyMatch(g -> g.isAbove(x, context.x).isEmpty())) {
                context.notSupported(false, y.behavior(), "Whether the guard " + Names.quoted(other.behavior()) + " can interrupt the guard "
                        + Names.quoted(y.behavior()) + " is not known, because a layer or its priority number is missing.");
                continue;
            }
            result.add(new Limited(other, yGuards.get(other).stream().filter(g -> g.isAbove(x, context.x).orElse(false)).toList(),
                    unknownGuards.contains(other), false));
        }
        return result;
    }

    /** Rule B26: if X gives one guard a higher priority than another, Y must do that too. */
    private void checkOrder(List<Guard> xGuards, List<Guard> all) {
        for (Guard first : xGuards) {
            for (Guard second : xGuards) {
                if (!first.isAbove(second, context.x).orElse(false)) continue;
                for (Guard a : all) {
                    if (!context.implementedProvided(a.behavior()).contains(first.behavior().iri())) continue;
                    for (Guard b : all) {
                        if (a.equals(b) || !context.implementedProvided(b.behavior()).contains(second.behavior().iri())) continue;
                        Optional<Boolean> above = a.isAbove(b, context.y);
                        if (above.isEmpty()) {
                            context.notSupported(false, a.behavior(), "Whether the guard " + Names.quoted(a.behavior())
                                    + " has a higher priority than " + Names.quoted(b.behavior())
                                    + " is not known, because a layer or its priority number is missing.");
                        } else if (!above.get()) {
                            context.error("B26", first.behavior(), a.behavior(), "The guard " + Names.quoted(a.behavior())
                                    + " must be on a layer with a higher priority (a smaller number) than " + Names.quoted(b.behavior())
                                    + ", as " + Names.quoted(first.behavior()) + " is in the specification.");
                        }
                    }
                }
            }
        }
    }

    /** Rule B22 for the states inside macros and other guards that a guard of X covers. */
    private void addOpenInside(Guard x, List<Guard> ys, List<Guard> all, Set<State> open) {
        Set<SubjectBehavior> inside = new LinkedHashSet<>(Guard.withMacros(yBehavior));
        inside.remove(yBehavior);
        for (Guard host : all) {
            Set<String> links = context.implementedProvided(host.behavior());
            Set<SubjectBehavior> own = Guard.withMacros(host.behavior());
            inside.addAll(own);
            boolean above = x.whole() && guards(xSubject, xBehavior, true).stream()
                    .anyMatch(h -> links.contains(h.behavior().iri()) && x.isAbove(h, context.x).orElse(false));
            if (above) {
                states(host.behavior()).stream().filter(s -> !isReturn(s) && s.kind() != State.Kind.REFERENCE)
                        .filter(s -> ys.stream().noneMatch(g -> g.whole() || g.states().contains(s))).forEach(open::add);
            }
        }
        for (SubjectBehavior b : inside) {
            for (State s : states(b)) {
                if (x.states().stream().anyMatch(t -> Context.implemented(s).contains(t.iri()))
                        && ys.stream().noneMatch(g -> g.whole() || g.states().contains(s))) open.add(s);
            }
        }
    }

    /** What can interrupt a guard of Y that implements one of X: guards of the whole behavior on a layer above it. */
    private List<Interrupter> interruptersOf(Guard x, Guard y) {
        List<Interrupter> result = new ArrayList<>();
        for (Guard other : yGuards.keySet()) {
            if (other.equals(y) || !other.whole()) continue;
            Optional<Boolean> above = other.isAbove(y, context.y);
            if (above.isPresent() && !above.get()) continue;
            List<Guard> same = yGuards.get(other).stream().filter(Guard::whole).toList();
            boolean permitted = unknownGuards.contains(other) || same.stream().anyMatch(g -> g.isAbove(x, context.x).orElse(false));
            boolean unknown = above.isEmpty() || same.stream().anyMatch(g -> g.isAbove(x, context.x).isEmpty());
            if (!permitted && unknown) {
                if (x.behavior().transitions().stream().noneMatch(BehaviorCheck::isFlow)) continue;
                context.notSupported(false, y.behavior(), "Whether the guard " + Names.quoted(other.behavior()) + " can interrupt the guard "
                        + Names.quoted(y.behavior()) + " is not known, because a layer or its priority number is missing.");
                continue;
            }
            result.add(new Interrupter("guard " + Names.of(other.behavior()), permitted, false));
        }
        return result;
    }

    /** Whether X has the same guard in this place, so that what it skips is allowed. */
    private boolean isPermitted(Guard g, int y) {
        return unknownGuards.contains(g) || yGuards.get(g).stream().anyMatch(x -> isGuardedInX(x, y));
    }

    /** Whether a state implements what a guard of X guards; a choice segment stands for everything in it. */
    private boolean isGuardedInX(Guard x, int y) {
        if (x.whole()) return true;
        List<Integer> places = new ArrayList<>(List.of(y));
        for (Segments.Path p : ySegments.pathsAround(state(y))) places.add(number.get(ySegments.segmentOf(p)));
        return x.states().stream().filter(s -> impl.containsKey(s.iri())).anyMatch(s -> places.stream().anyMatch(impl.get(s.iri())::contains)
                || between.contains(y) && impl.get(s.iri()).contains(number.get(state(y))));
    }

    private boolean guards(Guard g, int y) {
        return g.whole() || g.states().contains(state(y));
    }

    private void checkGuard(Guard x, List<Guard> yGuards) {
        SubjectBehavior xb = x.behavior();
        List<Guard> ys = yGuards.stream().filter(g -> context.implementedProvided(g.behavior()).contains(xb.iri())).toList();
        if (ys.isEmpty()) {
            boolean unreadable = Guard.of(ySubject, context.y).stream()
                    .anyMatch(b -> context.implementedProvided(b).contains(xb.iri()));
            Optional<SubjectBehavior> deactivated = Guard.all(ySubject, context.y).stream()
                    .filter(b -> context.implementedProvided(b).contains(xb.iri())).findFirst();
            if (!unreadable && deactivated.isPresent()) {
                context.error("B22", xb, deactivated.get(), "The guard " + Names.quoted(deactivated.get()) + " implements the guard "
                        + Names.quoted(xb) + ", but it is deactivated: its layer has a lower priority than the normal behavior.");
            } else if (!unreadable) {
                context.error("B22", xb, ySubject, "No guard of " + Names.quoted(ySubject) + " implements the guard "
                        + Names.quoted(xb) + ".");
            }
            return;
        }
        Set<State> open = new LinkedHashSet<>();
        for (int y = 0; y < yStates.size(); y++) {
            int n = y;
            if (!guardNames.containsKey(y) && isGuardedInX(x, y) && ys.stream().noneMatch(g -> guards(g, n))) open.add(state(y));
        }
        addOpenInside(x, ys, yGuards, open);
        if (!open.isEmpty()) {
            context.error("B22", xb, ys.getFirst().behavior(), "The guard " + Names.quoted(ys.getFirst().behavior()) + " must guard "
                    + (x.whole() ? "the whole behavior" : "every state that implements a guarded one") + ", but it does not guard "
                    + String.join(", ", open.stream().map(Names::quoted).distinct().toList()) + ".");
        }
        for (Guard g : ys) {
            BehaviorCheck check = new BehaviorCheck(context, implementers, xExchanges, xSubject, ySubject, xb, g.behavior());
            check.interrupters = interruptersOf(x, g);
            check.limited = limitedIn(x, g);
            check.run();
            if (!Context.implemented(g.first()).contains(x.first().iri())) {
                context.error("B22", x.first(), g.first(), "The guard " + Names.quoted(g.behavior()) + " starts with "
                        + Names.quoted(g.first()) + ", which does not implement " + Names.quoted(x.first()) + ", the first state of "
                        + Names.quoted(xb) + ".");
            }
            checkGuardEnds(x, g);
        }
    }

    private void checkGuardEnds(Guard x, Guard y) {
        String start = "The guard " + Names.quoted(y.behavior());
        String unlike = ", but " + Names.quoted(x.behavior()) + " cannot.";
        if (y.returns() && !x.returns()) {
            context.error("B22", x.behavior(), y.behavior(), start + " can return to the interrupted state" + unlike);
        }
        if (y.ends() && !x.ends()) context.error("B22", x.behavior(), y.behavior(), start + " can end the process" + unlike);
        if (x.ends() && !y.ends()) {
            context.error("B22", x.behavior(), y.behavior(), start + " cannot end the process, but " + Names.quoted(x.behavior()) + " can.");
        }
        for (State t : y.jumps()) {
            if (x.jumps().stream().noneMatch(s -> Context.implemented(t).contains(s.iri()))) {
                context.error("B22", x.behavior(), y.behavior(), start + " can continue in " + Names.quoted(t)
                        + ", which implements no state where " + Names.quoted(x.behavior()) + " can continue.");
            }
        }
    }

    private static List<State> members(State s) {
        if (s.kind() != State.Kind.GROUP) return List.of(s);
        Set<State> result = new LinkedHashSet<>();
        for (State inner : s.innerStates()) result.addAll(members(inner));
        return List.copyOf(result);
    }

    // ---------------------------------------------------------------- states

    private void checkStates() {
        for (State x : xStates.values()) {
            if (x.kind() == State.Kind.GROUP) continue;
            Set<Integer> numbers = impl.get(x.iri());
            Set<State> ys = states(numbers);
            if (isReturn(x) || x.kind() == State.Kind.REFERENCE) {
                boolean guard = Guard.isGuard(xBehavior);
                if (ys.isEmpty()) {
                    context.error(guard ? "B22" : "B19", x, yBehavior, "The " + (guard ? "guard " : "macro ") + Names.quoted(yBehavior)
                            + (isReturn(x) ? " never returns to its origin."
                            : " never continues in a state that implements " + Names.quoted(x.referencedState().orElseThrow()) + "."));
                }
                continue;
            }
            for (State y : ys) checkStateType(x, y);
            if (x.kind() == State.Kind.PLACEHOLDER) continue;
            int lower = x.isAbstract() ? bound(x, Alps.implementationLowerBound, 1) : 1;
            int upper = x.isAbstract() ? bound(x, Alps.implementationUpperBound, Integer.MAX_VALUE) : 1;
            if (lower > upper) {
                context.add("B2", Severity.SPECIFICATION_ERROR, x, null, "The lower bound of " + Names.quoted(x)
                        + " is above its upper bound.");
                continue;
            }
            if (ys.isEmpty() && (lower == 0 || isBetweenMerged(x))) {
                leftOut.add(x.iri());
            } else if (ys.isEmpty()) {
                context.error("M2", x, ySubject, "No state of " + who() + " implements " + Names.quoted(x) + ".");
            } else if (ys.size() < lower || ys.size() > upper) {
                context.error("B2", x, ySubject, ys.size() + " state(s) implement " + Names.quoted(x) + ", but "
                        + (ys.size() < lower ? "at least " + lower : "at most " + upper) + " may: " + ys.stream().map(Names::of).toList() + ".");
            }
            if (x.values(Alps.cycleAllowed).stream().anyMatch(v -> v.equals("false") || v.equals("0"))) {
                for (int y : onePerState(numbers)) {
                    if (flow.isInLoop(y, n -> isSame(n, y))) {
                        context.error("B3", x, state(y), "The process can come back to " + Names.quoted(state(y)) + ", which "
                                + Names.quoted(x) + " does not allow.");
                    }
                }
            }
        }
    }

    private static int bound(State x, String property, int otherwise) {
        for (String v : x.values(property)) {
            String text = v.strip();
            // Only the digits 0-9, as in all PASS libraries; parseInt would also read those of other scripts.
            if (!text.matches("[+-]?[0-9]+")) continue;
            try {
                int n = Integer.parseInt(text);
                if (n >= 0) return n;
            } catch (NumberFormatException e) {
                // Out of range: no bound, as for "*" and everything else that is not a number.
            }
        }
        return otherwise;
    }

    private void checkStateType(State x, State y) {
        boolean fits = switch (x.kind()) {
            case DO -> y.kind() == State.Kind.DO || y.kind() == State.Kind.MACRO;
            case SEND, RECEIVE, CHOICE_SEGMENT, CHOICE_SEGMENT_PATH -> x.kind() == y.kind();
            default -> true;
        };
        // An abstract state that does not say its type leaves it open.
        if (open && y.isAbstract() && (y.kind() == State.Kind.OTHER || y.kind() == State.Kind.PLACEHOLDER)) fits = true;
        if (!fits) {
            context.error("B1", x, y, "The " + y.kind().name().toLowerCase().replace('_', ' ') + " state " + Names.quoted(y)
                    + " cannot implement the " + x.kind().name().toLowerCase().replace('_', ' ') + " state " + Names.quoted(x) + ".");
        }
    }

    /** Whether a state only sends or receives abstract messages between subjects that Y merges (S3). */
    private boolean isBetweenMerged(State x) {
        if (x.kind() != State.Kind.SEND && x.kind() != State.Kind.RECEIVE) return false;
        List<Transition> messages = x.outgoingTransitions().stream()
                .filter(t -> t.kind() == Transition.Kind.SEND || t.kind() == Transition.Kind.RECEIVE).toList();
        return !messages.isEmpty() && messages.stream().allMatch(t -> t.partner().isPresent()
                && implementers.getOrDefault(t.partner().get().iri(), List.of()).stream().anyMatch(parts::contains)
                && xExchanges.stream().anyMatch(e -> isExchangeOf(e, t) && e.type() == Exchange.Type.ABSTRACT)
                && xExchanges.stream().noneMatch(e -> isExchangeOf(e, t) && e.type() != Exchange.Type.ABSTRACT));
    }

    private boolean isExchangeOf(Exchange e, Transition t) {
        boolean sends = t.kind() == Transition.Kind.SEND;
        return (sends ? e.sender() : e.receiver()).iri().equals(xSubject.iri())
                && (sends ? e.receiver() : e.sender()).iri().equals(t.partner().orElseThrow().iri())
                && (t.messageType().isEmpty() || e.message() == null || e.message().iri().equals(t.messageType().get().iri()));
    }

    /** Rule B11: one state of Y for several of X. */
    private void checkMergedStates() {
        for (int n = 0; n < yStates.size(); n++) {
            State y = state(n);
            List<State> xs = Context.implemented(y).stream().map(xStates::get).filter(s -> s != null).toList();
            if (xs.size() < 2) continue;
            for (State x : xs) {
                if (!x.isAbstract() && x.kind() != State.Kind.PLACEHOLDER || x.isFinalized()) {
                    context.error("B11", x, y, Names.quoted(y) + " implements several states, but " + Names.quoted(x)
                            + (x.isFinalized() ? " is finalized." : " is not abstract."));
                }
            }
            for (Edge e : edges) {
                boolean both = e.origins().stream().anyMatch(xs::contains) && e.targets().stream().anyMatch(xs::contains)
                        && !e.origins().equals(e.targets());
                if (both && (e.type() == AlpsType.FINALIZED || e.type() == AlpsType.FLOW_RESTRICTOR)) {
                    context.error("B11", e.transition(), y, Names.quoted(y) + " implements both ends of the "
                            + (e.type() == AlpsType.FINALIZED ? "final transition " : "flow restrictor ") + describe(e) + ".");
                }
            }
        }
    }

    /**
     * Takes the states Y may leave out away from X: {@code A -> D -> B} becomes {@code A -> B}. Without one clear
     * successor of D there is no such rule, and the order around D cannot be checked.
     */
    private void contractLeftOut() {
        for (String iri : leftOut) {
            State d = xStates.get(iri);
            List<Edge> out = edges.stream().filter(e -> e.origins().contains(d) && isFlow(e.transition())).toList();
            List<Edge> in = edges.stream().filter(e -> e.targets().contains(d) && isFlow(e.transition())).toList();
            List<Edge> result = new ArrayList<>(edges);
            result.removeIf(e -> e.origins().contains(d) || e.targets().contains(d));
            boolean simple = out.size() <= 1 && java.util.stream.Stream.concat(in.stream(), out.stream())
                    .noneMatch(e -> e.fromGroup() || e.toGroup() || e.type() == AlpsType.FINALIZED);
            if (!simple) {
                context.notSupported(true, d, "Y leaves out " + Names.quoted(d) + ", which is allowed. The order of the states"
                        + " around it was not checked.");
                out.forEach(e -> e.targets().forEach(t -> mayComeFirst.add(t.iri())));
            } else if (out.size() == 1) {
                Edge o = out.getFirst();
                if (d.isInitialState() || mayComeFirst.contains(iri)) o.targets().forEach(t -> mayComeFirst.add(t.iri()));
                for (Edge i : in) {
                    if (i.origins().contains(d)) continue; // a loop on D itself
                    AlpsType type = i.type() == o.type() || o.type() == AlpsType.NONE ? i.type()
                            : i.type() == AlpsType.NONE ? o.type() : null;
                    if (type != null) result.add(new Edge(i.transition(), type, i.origins(), o.targets(), false, false));
                }
            }
            edges = result;
        }
    }

    // ---------------------------------------------------------------- transitions

    boolean isImplemented(List<State> states) {
        return states.stream().noneMatch(s -> impl.get(s.iri()).isEmpty());
    }

    Set<Integer> impl(List<State> states) {
        Set<Integer> result = new TreeSet<>();
        states.forEach(s -> result.addAll(impl.get(s.iri())));
        return result;
    }

    static boolean implementsTransition(Transition y, Transition x) {
        return Context.implemented(y).contains(x.iri());
    }

    /** Whether one state of Y stands for both ends of the rule, which fulfils it (B11). */
    boolean isMerged(int y, Edge e) {
        return !e.fromGroup() && !e.origins().equals(e.targets())
                && e.targets().stream().allMatch(t -> impl.get(t.iri()).contains(y));
    }

    /** Rule B4: every transition of X exists, at every state that implements its origin. */
    private void checkExits() {
        for (Edge e : edges) {
            if (e.type() == AlpsType.FLOW_RESTRICTOR) continue;
            Transition x = e.transition();
            Set<Integer> origins = impl(e.origins());
            if (e.type() == AlpsType.ADVICE) {
                if (yTransitions().noneMatch(t -> implementsTransition(t, x))) {
                    context.add("B15", Severity.NOTE, x, null, "The advice " + describe(e) + " is not followed.");
                }
                continue;
            }
            if (!isImplemented(e.origins())) continue; // a missing state is reported; a placeholder that nothing leads to demands nothing
            boolean any = false;
            for (int y : onePerState(origins)) {
                List<Transition> found = exits(y).stream().filter(t -> implementsTransition(t, x)).toList();
                any |= !found.isEmpty();
                found.forEach(t -> checkTransition(e, t));
                if (found.isEmpty() && !e.fromGroup() && !isMerged(y, e)) {
                    context.error("B4", x, state(y), "No exit of " + Names.quoted(state(y)) + " implements the transition "
                            + describe(e) + ".");
                }
            }
            if (e.fromGroup() && !any) {
                context.error("B4", x, ySubject, "No exit of the states that implement the group implements the transition "
                        + describe(e) + ".");
            }
            for (Transition t : yTransitions().toList()) {
                if (isFlow(t) && implementsTransition(t, x)
                        && members(t.source().orElseThrow()).stream().noneMatch(states(origins)::contains)) {
                    context.error("B4", x, t, "The transition " + Names.quoted(t) + " implements " + describe(e) + ", but it starts at "
                            + Names.quoted(t.source().orElseThrow()) + ", which does not implement its origin.");
                }
            }
        }
    }

    private java.util.stream.Stream<Transition> yTransitions() {
        return yPath != null ? yPath.transitions(yBehavior).stream() : yBehaviors.stream().flatMap(b -> b.transitions().stream());
    }

    private void checkTransition(Edge e, Transition y) {
        Transition x = e.transition();
        boolean special = x.kind() == Transition.Kind.TIME || x.kind() == Transition.Kind.USER_CANCEL
                || x.kind() == Transition.Kind.SENDING_FAILED;
        boolean openKind = !special && (x.kind() == Transition.Kind.OTHER || open && y.kind() == Transition.Kind.OTHER
                || e.origins().stream().anyMatch(s -> s.kind() == State.Kind.OTHER || s.kind() == State.Kind.PLACEHOLDER));
        if (!openKind && x.kind() != y.kind()) {
            context.error("B4", x, y, "The " + kind(y) + " transition " + Names.quoted(y) + " cannot implement the " + kind(x)
                    + " transition " + describe(e) + ".");
            return;
        }
        x.partner().ifPresent(partner -> {
            List<Subject> allowed = implementers.getOrDefault(partner.iri(), List.of());
            if (allowed.isEmpty()) return; // reported with the subject
            if (open && y.partner().isEmpty()) return;
            if (y.partner().isEmpty() || !allowed.contains(y.partner().get())) {
                context.error("B4", x, y, Names.quoted(y) + " has " + y.partner().map(Names::quoted).orElse("no subject")
                        + " as its partner, which does not implement " + Names.quoted(partner) + ".");
            }
        });
        x.messageType().filter(m -> !open || y.messageType().isPresent()).ifPresent(message -> {
            Messages.Match match = context.messages.match(y.messageType().orElse(null), message);
            if (match == Messages.Match.YES) return;
            boolean open = match == Messages.Match.UNKNOWN && context.mode == Mode.OPEN_WORLD;
            context.add("N1", open ? Severity.NOT_CHECKED : Severity.ERROR, x, y, Names.quoted(y) + " uses "
                    + y.messageType().map(Names::quoted).orElse("no message") + (open ? ", whose parent is in neither model. It may be "
                    : ", which neither implements nor is a sub-class of ") + Names.quoted(message) + ".");
        });
        if (x.timeout().isPresent() && !x.timeout().equals(y.timeout())) {
            context.add("B4", Severity.WARNING, x, y, "The timeout of " + Names.quoted(y) + " is " + y.timeout().orElse("not set")
                    + ", in the specification it is " + x.timeout().get() + ".");
        }
    }

    private static String kind(Transition t) {
        return t.kind().name().toLowerCase().replace('_', ' ');
    }

    /** Rule B14: a finalized state has exactly its exits. */
    private void checkFinalizedStates() {
        for (State x : xStates.values()) {
            if (!x.isFinalized()) continue;
            for (int y : onePerState(impl.get(x.iri()))) {
                for (Transition t : exits(y)) {
                    boolean known = edges.stream().anyMatch(e -> e.type() != AlpsType.FLOW_RESTRICTOR
                            && e.origins().contains(x) && implementsTransition(t, e.transition()));
                    if (!known) {
                        context.error("B14", x, state(y), "The state " + Names.quoted(x) + " is finalized, but "
                                + Names.quoted(state(y)) + " has the additional exit " + Names.quoted(t) + ".");
                    }
                }
                for (int guard : flow.additionalGuards(y)) {
                    context.error("B23", x, state(y), "The state " + Names.quoted(x) + " is finalized, but the " + guardNames.get(guard)
                            + " can interrupt " + Names.quoted(state(y)) + " without returning to it.");
                }
            }
        }
    }

    // ---------------------------------------------------------------- what must come after

    /** Rules B5, B7, B8, B12 and B16, from every state that implements the origin. */
    private void checkTriggers() {
        for (State x : xStates.values()) {
            List<Edge> own = edges.stream().filter(e -> !e.fromGroup() && e.origins().contains(x)).toList();
            List<Edge> demands = own.stream().filter(e -> e.triggers() && isImplemented(e.targets())).toList();
            List<Edge> known = own.stream().filter(e -> isFlow(e.transition())).toList();
            if (demands.isEmpty()) continue;
            // Additional exits may also lead to what a precedence transition of X leads to. Nothing can be said if an
            // exit of X leads to a placeholder.
            List<Edge> outcomes = known.stream().filter(e -> isImplemented(e.targets())).toList();
            boolean free = outcomes.size() < known.size();
            for (int y : onePerState(impl.get(x.iri()))) {
                List<Edge> open = demands.stream().filter(e -> !isMerged(y, e)).toList();
                if (open.isEmpty()) continue;
                if (state(y).isEndState() && !x.isEndState() && !free && open.size() == demands.size()) {
                    context.add(open.getFirst().rule(), Severity.ERROR, open.getFirst().transition(), state(y),
                            "The process can end in " + Names.quoted(state(y)) + ", but " + demanded(outcomes) + " must come after it.",
                            names(flow.runTo(y), List.of(y)));
                }
                if (!free && open.size() == demands.size()) checkAbandoned(state(y), impl.get(x.iri()), outcomes);
                for (int guard : flow.additionalGuards(y)) {
                    if (!free && open.size() == demands.size()) checkAdditionalExit(y, guard, leaving(y, guard), outcomes);
                }
                for (Transition t : exits(y)) {
                    List<Edge> labelled = known.stream().filter(e -> implementsTransition(t, e.transition())).toList();
                    if (labelled.isEmpty()) {
                        if (free || open.size() != demands.size()) continue;
                        for (int start : after(t)) checkAdditionalExit(y, start, leaving(y, t), outcomes);
                    } else {
                        for (Edge e : labelled) checkKnownExit(y, t, e);
                    }
                }
            }
            // Precedence alone demands nothing after A, but its exit must be able to lead to B.
        }
        for (Edge e : edges) {
            if (e.type() != AlpsType.PRECEDENCE || !isImplemented(e.targets()) || !isImplemented(e.origins())) continue;
            for (int y : onePerState(impl(e.origins()))) {
                for (Transition t : exits(y)) {
                    if (!implementsTransition(t, e.transition())) continue;
                    Set<Integer> reachable = flow.reachable(after(t));
                    if (reachable.isEmpty()) continue; // the state itself is never reached
                    if (reachable.stream().anyMatch(flow::isGap)) continue;
                    for (State b : e.targets()) {
                        if (reachable.stream().noneMatch(impl.get(b.iri())::contains)) {
                            context.error("B16", e.transition(), state(y), "After " + leaving(y, t) + ", " + Names.quoted(b)
                                    + " can never be reached.");
                        }
                    }
                }
            }
        }
    }

    private void checkKnownExit(int y, Transition t, Edge e) {
        if (!e.triggers() || !isImplemented(e.targets()) || isMerged(y, e)) return;
        int all = (1 << e.targets().size()) - 1;
        for (int start : after(t)) report(y, start, leaving(y, t), List.of(e), true, flow.obligation(start, 0, visiting(e.targets()),
                s -> s.memory() != all && !flow.isGap(s.state()), s -> s.memory() == all || flow.isGap(s.state())));
    }

    /**
     * A state in a path need not be left by its own exits: the path can be given up, or a timeout or a guard can end the
     * whole segment while another path goes on. What must come after this state must come anyway.
     */
    private void checkAbandoned(State y, Set<Integer> numbers, List<Edge> demands) {
        List<Segments.Path> around = ySegments.pathsAround(y);
        if (yPath != null) around = around.subList(0, (int) around.stream().takeWhile(p -> !p.state().equals(yPath.state())).count());
        if (around.isEmpty()) return;
        boolean guarded = numbers.stream().anyMatch(n -> state(n).equals(y) && !flow.additionalGuards(n).isEmpty());
        Optional<Segments.Path> given = around.stream().filter(p -> p.optionalToEnd()
                || Situations.exits(ySegments.segmentOf(p)).stream().anyMatch(Situations::isAnytime)).findFirst();
        if (given.isEmpty() && !guarded) return;
        Segments.Path path = given.orElse(around.getFirst());
        List<State> targets = demands.stream().flatMap(e -> e.targets().stream()).distinct().toList();
        if (targets.size() > 30) return; // reported with the exits
        List<Integer> enough = demands.stream().map(e -> e.targets().stream().mapToInt(b -> 1 << targets.indexOf(b))
                .reduce(0, (a, b) -> a | b)).toList();
        Predicate<Flow.Step> done = s -> enough.stream().anyMatch(m -> (s.memory() & m) == m);
        for (int n : numbers) {
            if (!state(n).equals(y) || unreached.contains(n)) continue;
            report(n, n, (path.optionalToEnd() ? "giving up" : "interrupting") + " the path " + Names.quoted(path.state()) + " in " + Names.quoted(y), demands, false,
                    flow.obligation(n, 0, visiting(targets), done.negate(), done));
        }
    }

    /** An exit only Y has must lead to what one of the exits of X demands, or back to where it started (B8). */
    private void checkAdditionalExit(int y, int start, String leaving, List<Edge> demands) {
        List<State> targets = demands.stream().flatMap(e -> e.targets().stream()).distinct().toList();
        if (targets.size() > 30) {
            context.notSupported(true, demands.getFirst().transition(), "The origin of " + describe(demands.getFirst())
                    + " has too many targets to check additional exits.");
            return;
        }
        List<Integer> enough = demands.stream().map(e -> e.targets().stream().mapToInt(b -> 1 << targets.indexOf(b))
                .reduce(0, (a, b) -> a | b)).toList();
        Predicate<Flow.Step> done = s -> isSame(s.state(), y) || flow.isGap(s.state()) || enough.stream().anyMatch(m -> (s.memory() & m) == m);
        report(y, start, leaving, demands, false, flow.obligation(start, 0, visiting(targets), done.negate(), done));
    }

    /**
     * Endless loops do not break the specification and only give a note, unless a transition of X ({@code required}) leads
     * nowhere else: then it is not implemented.
     */
    private void report(int y, int start, String leaving, List<Edge> demands, boolean required, Flow.Failure failure) {
        if (failure == null) return;
        String what = demanded(demands);
        Edge e = demands.getFirst();
        // In a choice segment the example must also lead to the right situation of the other paths.
        boolean known = situations.isEmpty() || !isFlattened(state(y));
        List<Integer> before = new ArrayList<>(flow.runTo(known ? y : start));
        if (known) before.add(y);
        switch (failure.kind()) {
            case ENDS -> context.add(e.rule(), Severity.ERROR, e.transition(), state(y), "After " + leaving
                    + (abandoned.contains(failure.run().getLast()) ? " " + Names.quoted(yBehavior) + " is given up" : " the process can end")
                    + " without " + what + ".", names(before, failure.run()));
            case UNREACHABLE -> context.add("B16", required ? Severity.ERROR : Severity.NOTE, e.transition(), state(y), "After " + leaving + ", "
                    + what + " can never be reached.", names(before, failure.run()));
            case TRAPPED -> context.add("B16", Severity.NOTE, e.transition(), state(y), "After " + leaving
                    + " the process can get to where " + what + " can no longer be reached.", names(before, failure.run()));
        }
    }

    private String leaving(int y, Transition t) {
        return "leaving " + Names.quoted(state(y)) + " by " + Names.quoted(t);
    }

    private String leaving(int y, int guard) {
        return "interrupting " + Names.quoted(state(y)) + " by the " + guardNames.get(guard);
    }

    static String demanded(List<Edge> demands) {
        return String.join(" or ", new LinkedHashSet<>(demands.stream().map(e -> namesOf(e.targets())).toList()));
    }

    /** Remembers which of the given states of X the run has visited, one bit each. */
    private BiFunction<Integer, Integer, Integer> visiting(List<State> states) {
        List<Set<Integer>> bits = states.stream().map(s -> impl.get(s.iri())).toList();
        return (state, memory) -> {
            int m = memory;
            for (int i = 0; i < bits.size(); i++) {
                if (bits.get(i).contains(state)) m |= 1 << i;
            }
            return m;
        };
    }

    // ---------------------------------------------------------------- what must come before

    /** Rules B6 and B7: B only after one of its origins in X; for a group after all its members (B13). */
    private void checkPrecedences() {
        Map<State, List<Edge>> before = new LinkedHashMap<>();
        for (Edge e : edges) {
            if (e.precedes()) e.targets().forEach(b -> before.computeIfAbsent(b, k -> new ArrayList<>()).add(e));
        }
        before.forEach((b, rules) -> {
            Set<Integer> targets = impl.get(b.iri());
            if (targets.isEmpty() || b.isInitialState() || mayComeFirst.contains(b.iri())) return;
            if (!rules.stream().allMatch(e -> isImplemented(e.origins()))) return;
            // Single origins need no memory of their own: one bit for all of them. Groups need one bit per member.
            Set<Integer> single = new HashSet<>();
            List<State> members = new ArrayList<>();
            for (Edge e : rules) {
                if (!e.fromGroup()) single.addAll(impl(e.origins()));
                else e.origins().stream().filter(s -> !members.contains(s)).forEach(members::add);
            }
            if (members.size() > MAX_GROUP) {
                context.notSupported(true, b, "The groups before " + Names.quoted(b) + " have too many states.");
                return;
            }
            List<Integer> enough = rules.stream().filter(Edge::fromGroup).map(e -> e.origins().stream()
                    .mapToInt(s -> 2 << members.indexOf(s)).reduce(0, (p, q) -> p | q)).toList();
            BiFunction<Integer, Integer, Integer> visited = visiting(members);
            // Two more bits: in a guard that X has too, and in the state it led to, which may come without its origins.
            int bits = members.size() + 1;
            int guard = 1 << bits;
            int excused = 2 << bits;
            BiFunction<Integer, Integer, Integer> remember = (state, memory) -> {
                int m = memory & (guard - 1);
                if (flow.isPermitted(state)) return m | guard;
                // What is open about B itself comes after it.
                if (flow.isGap(state) && !targets.contains(state)) return m | 1;
                return visited.apply(state, m >> 1) << 1 | m & 1 | (single.contains(state) ? 1 : 0)
                        | ((memory & guard) != 0 ? excused : 0);
            };
            Predicate<Flow.Step> allowed = s -> (s.memory() & 1) != 0
                    || enough.stream().anyMatch(m -> (s.memory() & m) == m);
            List<Integer> run = flow.findAll(flow.initial, 0, remember,
                    s -> targets.contains(s.state()) && !allowed.test(s) && (s.memory() & excused) == 0, allowed);
            if (run != null) {
                Edge e = rules.getFirst();
                String origins = String.join(" or ", new LinkedHashSet<>(rules.stream().map(r -> namesOf(r.origins())).toList()));
                context.add(e.rule(), Severity.ERROR, e.transition(), state(run.getLast()), Names.quoted(state(run.getLast()))
                        + " can come without " + origins + " before it.", names(run));
            }
        });
    }

    // ---------------------------------------------------------------- groups as origins

    /** Rule B13: once all members were visited, C must come; and all must be able to happen in one run. */
    private void checkGroupOrigins() {
        for (Edge e : edges) {
            if (!e.fromGroup() || !isFlow(e.transition()) || !isImplemented(e.origins())) continue;
            int all = (1 << e.origins().size()) - 1;
            BiFunction<Integer, Integer, Integer> visited = visiting(e.origins());
            Set<Integer> members = impl(e.origins());
            if (flow.findAll(flow.initial, 0, visited, s -> s.memory() == all, s -> false) == null) {
                if (flow.reachable(List.of(flow.initial)).stream().anyMatch(flow::isGap)) continue;
                context.error("B13", e.transition(), ySubject, "No run visits all of " + namesOf(e.origins()) + ", but only together they lead to "
                        + namesOf(e.targets()) + ".");
                continue;
            }
            if (!e.triggers() || !isImplemented(e.targets())) continue;
            for (State c : e.targets()) {
                Set<Integer> targets = impl.get(c.iri());
                int done = all + 1;
                BiFunction<Integer, Integer, Integer> remember = (state, memory) -> {
                    int m = visited.apply(state, memory & all);
                    if (targets.contains(state) || flow.isGap(state)) return m == all ? m | done : m;
                    return members.contains(state) ? m : m | memory & done;
                };
                Flow.Failure failure = flow.obligation(flow.initial, 0, remember, s -> s.memory() == all, s -> false);
                if (failure != null) {
                    boolean ends = failure.kind() == Flow.Failure.Kind.ENDS;
                    context.add("B13", ends ? Severity.ERROR : Severity.NOTE, e.transition(), ySubject, "After "
                            + namesOf(e.origins()) + " the process can " + (ends ? "end without " : "get to where it can no longer reach ")
                            + Names.quoted(c) + ".", names(failure.run()));
                }
            }
        }
    }

    // ---------------------------------------------------------------- final transitions and flow restrictors

    /** Rule B9: a final transition is a standard one (checked with the others) that also leads directly to its target. */
    private void checkFinalTransitions() {
        for (Edge e : edges) {
            if (e.type() != AlpsType.FINALIZED || !isImplemented(e.origins()) || !isImplemented(e.targets())) continue;
            Set<Integer> targets = impl(e.targets());
            for (int y : onePerState(impl(e.origins()))) {
                for (Transition t : exits(y)) {
                    if (implementsTransition(t, e.transition())
                            && members(t.target().orElseThrow()).stream().noneMatch(states(targets)::contains)) {
                        context.add("B9", Severity.ERROR, e.transition(), t, "The final transition " + describe(e)
                                + " must lead directly to " + namesOf(e.targets()) + ".", names(step(y, t)));
                    }
                }
            }
        }
    }

    /** Rule B10. */
    private void checkFlowRestrictors() {
        for (Edge e : edges) {
            if (e.type() != AlpsType.FLOW_RESTRICTOR) continue;
            restrict(e, e.origins(), e.targets());
            if (e.transition().values(Alps.isBiDirectional).stream().anyMatch(v -> v.equals("true") || v.equals("1"))) {
                restrict(e, e.targets(), e.origins());
            }
        }
    }

    private void restrict(Edge e, List<State> origins, List<State> targets) {
        Set<Integer> forbidden = impl(targets);
        for (int y : impl(origins)) {
            for (int next : flow.next(y)) {
                List<Integer> run = flow.find(next, 0, (s, m) -> 0, s -> forbidden.contains(s.state()), s -> false);
                if (run == null) continue;
                List<Integer> before = new ArrayList<>(flow.runTo(y));
                before.add(y);
                context.add("B10", Severity.ERROR, e.transition(), state(y), Names.quoted(state(run.getLast()))
                        + " can come after " + Names.quoted(state(y)) + ", which a flow restrictor forbids.", names(before, run));
                break;
            }
        }
    }

    private void checkReachability() {
        if (open) return; // how a state is reached may be left open
        Set<State> reachable = states(flow.reachable(List.of(flow.initial)));
        impl.forEach((iri, ys) -> {
            for (State y : states(ys)) {
                if (!reachable.contains(y)) {
                    context.add("M2", Severity.WARNING, xStates.get(iri), y, Names.quoted(y) + " implements "
                            + Names.quoted(xStates.get(iri)) + ", but no run ever gets there.");
                }
            }
        });
    }

    // ---------------------------------------------------------------- choice segments

    /** Rules H4 and H5: a choice segment of X is there in Y with the same paths, and each path is compared on its own. */
    private void checkSegments() {
        for (State x : xSegments.segments()) {
            if (!impl.containsKey(x.iri())) continue; // in a path, compared with that
            for (State y : states(impl.get(x.iri()))) {
                if (y.kind() == State.Kind.CHOICE_SEGMENT) checkSegment(x, y);
            }
        }
        if (!xSegments.isEmpty() && xPath == null) checkPlaces();
    }

    /** Rule H8: a choice segment is not split up; one of the parts has it as a whole. */
    private void checkSegmentsTogether() {
        xSegments = Segments.of(xBehavior);
        for (State x : xSegments.segments()) {
            List<State> found = yBehaviors.stream().flatMap(b -> states(b).stream()).filter(y -> y.kind() == State.Kind.CHOICE_SEGMENT
                    && Context.implemented(y).contains(x.iri())).toList();
            if (found.size() == 1) continue;
            context.error("H8", x, ySubject, "The choice segment " + Names.quoted(x) + " must not be split up: exactly one of " + who()
                    + " must have it as a whole, but " + (found.isEmpty() ? "none" : "several") + " of them implement it.");
        }
        if (!xSegments.isEmpty()) checkPlaces();
    }

    private void checkPlaces() {
        Map<String, Segments.Path> inside = new HashMap<>();
        for (State s : states(xBehavior)) if (xSegments.pathOf(s) != null) inside.put(s.iri(), xSegments.pathOf(s));
        for (Transition t : xBehavior.transitions()) {
            if (xSegments.isInside(t)) inside.put(t.iri(), xSegments.pathOf(t.source().orElseThrow()));
        }
        for (SubjectBehavior b : yBehaviors) {
            Segments segments = Segments.of(b);
            for (State s : states(b)) checkPlace(s, segments.pathsAround(s), inside);
            for (Transition t : b.transitions()) t.source().ifPresent(s -> checkPlace(t, segments.pathsAround(s), inside));
        }
    }

    /** What implements something in a path of X must lie in the path that implements this one. */
    private void checkPlace(PassElement y, List<Segments.Path> places, Map<String, Segments.Path> inside) {
        for (String iri : Context.implemented(y)) {
            Segments.Path path = inside.get(iri);
            if (path == null || places.stream().anyMatch(p -> Context.implemented(p.state()).contains(path.state().iri()))) continue;
            PassElement x = context.inX(iri).orElseThrow();
            context.error("H4", x, y, Names.quoted(y) + " implements " + Names.quoted(x) + ", but it does not lie in a path that implements "
                    + Names.quoted(path.state()) + ".");
        }
    }

    /**
     * Rule H10: only what X has too can end a segment of X before its paths are finished. Everything else must come back
     * to the segment. Returns whether there is something that does.
     */
    private boolean checkInterruptions(State x, State y) {
        if (xSegments.paths(x).stream().allMatch(p -> p.optionalToStart() && p.optionalToEnd())) return false;
        Map<Integer, Situations.Place> active = new HashMap<>();
        for (Situations s : situations.values()) {
            s.known.forEach((situation, n) -> {
                Situations.Place place = s.find(situation, y);
                if (place != null) active.put(n, place);
            });
        }
        Set<Integer> allowed = new HashSet<>();
        for (Transition t : Situations.exits(y)) {
            if (Situations.isAnytime(t) && Situations.exits(x).stream().anyMatch(e -> Situations.isAnytime(e) && implementsTransition(t, e))) {
                allowed.addAll(after(t));
            }
        }
        Situations any = situations.values().iterator().next();
        Predicate<Flow.Step> back = s -> active.containsKey(s.state()) || flow.isGap(s.state());
        boolean result = false;
        for (int n : new TreeSet<>(active.keySet())) {
            for (int next : flow.next(n)) {
                if (active.containsKey(next) || allowed.contains(next) || flow.isPermitted(next) || flow.isGap(next) || any.isFinished(active.get(n))) continue;
                result = true;
                Flow.Failure failure = flow.obligation(next, 0, (s, m) -> 0, back.negate(), back);
                if (failure == null) continue;
                List<Integer> before = new ArrayList<>(flow.runTo(n));
                before.add(n);
                context.add("H10", Severity.ERROR, x, y, "The choice segment " + Names.quoted(y) + " can be left before its paths are finished, "
                        + (guardNames.containsKey(next) ? "by the " + guardNames.get(next) : "to " + Names.quoted(state(next)))
                        + ", without coming back to it. " + Names.quoted(x) + " does not allow that.", names(before, failure.run()));
                return false; // said once is enough
            }
        }
        return result;
    }

    private void checkSegment(State x, State y) {
        boolean interrupted = checkInterruptions(x, y) || interruptedAbove;
        List<Segments.Path> yPaths = ySegments.paths(y);
        for (Segments.Path p : xSegments.paths(x)) {
            List<Segments.Path> found = yPaths.stream().filter(q -> Context.implemented(q.state()).contains(p.state().iri())).toList();
            if (found.size() != 1) {
                context.error("H4", p.state(), y, (found.isEmpty() ? "No path" : "More than one path") + " of the choice segment " + Names.quoted(y)
                        + " implements the path " + Names.quoted(p.state()) + ".");
                continue;
            }
            Segments.Path q = found.getFirst();
            if (p.optionalToStart() != q.optionalToStart()) {
                context.error("H4", p.state(), q.state(), "The path " + Names.quoted(q.state()) + " is " + (q.optionalToStart() ? "optional" : "mandatory")
                        + " to start, but " + Names.quoted(p.state()) + " is not.");
            }
            if (p.optionalToEnd() != q.optionalToEnd()) {
                context.error("H4", p.state(), q.state(), "The path " + Names.quoted(q.state()) + " is " + (q.optionalToEnd() ? "optional" : "mandatory")
                        + " to end, but " + Names.quoted(p.state()) + " is not.");
            }
            BehaviorCheck check = new BehaviorCheck(this, p, q, parts.get(partOf.get(number.get(y))));
            check.interruptedAbove = interrupted;
            if (check.readPath(open, interrupted)) {
                check.checkRules();
                check.checkSegments();
            }
        }
        for (Segments.Path q : yPaths) {
            long count = xSegments.paths(x).stream().filter(p -> Context.implemented(q.state()).contains(p.state().iri())).count();
            if (count == 1) continue;
            context.error("H4", x, q.state(), "The path " + Names.quoted(q.state()) + " implements " + (count == 0 ? "no path" : "several paths")
                    + " of the choice segment " + Names.quoted(x) + ", which must stay as it is.");
        }
    }

    /** Rule B18: where X calls a macro, Y must call the same one, or one that implements it. */
    private void checkMacros() {
        for (State x : xStates.values()) {
            for (PassElement macro : x.related(StandardPass.referencesMacroBehavior)) {
                for (State y : states(impl.get(x.iri()))) checkCall(x, macro, y);
            }
        }
    }

    private void checkCall(State x, PassElement macro, State y) {
        List<PassElement> called = y.related(StandardPass.referencesMacroBehavior);
        if (called.stream().anyMatch(c -> c.iri().equals(macro.iri()))) {
            boolean demands = context.inX(macro.iri()).orElse(null) instanceof SubjectBehavior m && m.transitions().stream().anyMatch(BehaviorCheck::isFlow);
            java.util.stream.Stream.concat(top.interruptersOf(y).stream(), timeoutsOf(x, y).stream())
                    .filter(i -> demands && !i.permitted() && !i.restarts()).findFirst()
                    .ifPresent(i -> context.notSupported(false, y, "The " + i.name() + " can interrupt the macro " + Names.quoted(macro)
                            + " of the specification, which " + Names.quoted(y) + " calls directly. Whether its rules still hold then is not checked yet."));
            return;
        }
        String start = Names.quoted(x) + " calls the macro " + Names.quoted(macro) + ", but " + Names.quoted(y);
        if (called.isEmpty()) {
            context.error("B18", x, y, start + " calls none.");
            return;
        }
        Optional<SubjectBehavior> own = y.macroBehavior();
        if (own.isEmpty()) {
            if (context.inX(called.getFirst().iri()).isPresent()) {
                context.error("B18", x, y, start + " calls the macro " + Names.quoted(called.getFirst()) + ".");
            } else {
                context.add("M5", context.mode == Mode.STRICT ? Severity.ERROR : Severity.NOT_CHECKED, x, y, start + " calls the macro <"
                        + called.getFirst().iri() + ">, which is not available. It may or may not implement the required one.");
            }
        } else if (!context.implementedProvided(own.get()).contains(macro.iri())) {
            context.error("B18", x, y, start + " calls the macro " + Names.quoted(own.get()) + ", which does not implement it.");
        } else if (context.inX(macro.iri()).orElse(null) instanceof SubjectBehavior xMacro) {
            BehaviorCheck check = new BehaviorCheck(context, implementers, xExchanges, xSubject, parts.get(partOf.get(number.get(y))), xMacro, own.get());
            check.interrupters = new ArrayList<>(top.interruptersOf(y));
            check.interrupters.addAll(timeoutsOf(x, y));
            check.limited = top.limitedIn(y);
            check.run();
        } else {
            context.notSupported(true, x, "The macro that " + Names.quoted(x) + " calls is not available.");
        }
    }

    // ---------------------------------------------------------------- texts

    static String describe(Edge e) {
        return Names.quoted(e.transition()) + " (" + namesOf(e.origins()) + " to " + namesOf(e.targets()) + ")";
    }

    static String namesOf(List<State> states) {
        return String.join(" and ", states.stream().map(Names::quoted).toList());
    }

    @SafeVarargs
    private List<String> names(List<Integer>... runs) {
        List<String> result = new ArrayList<>();
        for (List<Integer> run : runs) run.stream().filter(n -> !between.contains(n)).forEach(n -> result.add(guardNames.getOrDefault(n, Names.of(state(n)))));
        return result;
    }
}
