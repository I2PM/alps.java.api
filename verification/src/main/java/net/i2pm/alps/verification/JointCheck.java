package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.verification.BehaviorCheck.Edge;
import net.i2pm.alps.verification.JointRuns.Memory;
import net.i2pm.alps.verification.JointRuns.Node;
import net.i2pm.alps.verification.JointRuns.Step;
import net.i2pm.alps.vocab.Alps;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Predicate;

/**
 * The rules about order for a behavior of X that several subjects of Y share (rule S11): what must come after, what must
 * come before, and what must not come after a state, in every joint run of them. In contrast to a single subject, others
 * go on while one is in a state. So a state counts as done when it is left, and as started when it is entered.
 */
final class JointCheck {

    private record Violation(String rule, Severity severity, PassElement x, PassElement y, String message, List<String> run) { }

    private final Context context;
    private final BehaviorCheck check;
    private final JointRuns.Parts parts;
    private JointRuns runs;
    private Map<String, Violation> found;

    JointCheck(Context context, BehaviorCheck check, JointRuns.Parts parts) {
        this.context = context;
        this.check = check;
        this.parts = parts;
    }

    void run() {
        // Every run found here can really happen, if messages from outside may come at any time.
        Map<String, Violation> possible = violations(false, false);
        if (possible == null) return;
        JointRuns first = runs;
        checkReachability();
        boolean waitsForOthers = !first.informed.isEmpty();
        Map<String, Violation> certain = waitsForOthers ? violations(false, true) : possible;
        boolean certainIncomplete = runs.incomplete;
        // Every possible run is in here, but maybe others too.
        Map<String, Violation> all = first.incomplete ? violations(true, false) : possible;
        Map<String, Violation> allCertain = waitsForOthers && certainIncomplete ? violations(true, true) : certain;
        if (certain == null || all == null || allCertain == null) return;
        boolean undecided = all.keySet().stream().anyMatch(k -> !possible.containsKey(k));
        for (var e : possible.entrySet()) {
            Violation v = certain.getOrDefault(e.getKey(), e.getValue());
            if (v.severity() == Severity.NOTE || certain.containsKey(e.getKey())) {
                context.add(v.rule(), v.severity(), v.x(), v.y(), v.message(), v.run());
            } else if (allCertain.containsKey(e.getKey())) {
                undecided = true;
            } else {
                context.add("S11", Severity.WARNING, v.x(), v.y(), v.message() + " This cannot happen if "
                        + String.join(" and ", first.informed.stream().map(Names::quoted).toList())
                        + " always pass(es) things on in the right order and to the right process. That is not checked.", v.run());
            }
        }
        if (undecided) {
            context.notSupported(false, parts.subjects().getFirst(), "More and more messages can wait between " + check.who()
                    + ", so not every rule could be decided for all their runs.");
        }
    }

    private Map<String, Violation> violations(boolean unbounded, boolean afterNews) {
        runs = new JointRuns(parts, unbounded, afterNews);
        if (runs.tooLarge) {
            context.notSupported(false, parts.subjects().getFirst(), "There are too many ways how " + check.who()
                    + " can work together. The order of their states was not checked.");
            return null;
        }
        found = new LinkedHashMap<>();
        checkTriggers();
        checkPrecedences();
        checkGroupOrigins();
        checkFlowRestrictors();
        return found;
    }

    private void add(String key, String rule, Severity severity, PassElement x, PassElement y, String message, List<Integer> run) {
        found.putIfAbsent(key, new Violation(rule, severity, x, y, message, names(run)));
    }

    private List<String> names(List<Integer> run) {
        List<String> result = new ArrayList<>();
        for (int n : run) {
            for (int s : runs.nodes.get(n).entered()) {
                result.add(Names.of(parts.subjects().get(parts.part(s))) + ": " + Names.of(parts.state(s)));
            }
        }
        return result;
    }

    // ---------------------------------------------------------------- what must come after

    private void checkTriggers() {
        for (State x : check.xStates().values()) {
            List<Edge> own = check.edges().stream().filter(e -> !e.fromGroup() && e.origins().contains(x)).toList();
            List<Edge> demands = own.stream().filter(e -> e.triggers() && check.isImplemented(e.targets())).toList();
            List<Edge> known = own.stream().filter(e -> BehaviorCheck.isFlow(e.transition())).toList();
            List<Edge> outcomes = known.stream().filter(e -> check.isImplemented(e.targets())).toList();
            boolean free = outcomes.size() < known.size();
            for (int y : check.impl(List.of(x))) {
                List<Edge> open = demands.stream().filter(e -> !check.isMerged(y, e)).toList();
                boolean strict = !free && !open.isEmpty() && open.size() == demands.size();
                if (strict && !(x.isEndState() && parts.state(y).isEndState())) checkStaying(y, outcomes);
                for (Transition t : parts.exits(y)) {
                    List<Edge> labelled = known.stream().filter(e -> BehaviorCheck.implementsTransition(t, e.transition())).toList();
                    if (labelled.isEmpty() && strict) checkExit(y, t, outcomes, false);
                    for (Edge e : labelled) {
                        if (e.triggers() && check.isImplemented(e.targets()) && !check.isMerged(y, e)) checkExit(y, t, List.of(e), true);
                        if (e.type() == Transition.AlpsType.PRECEDENCE && check.isImplemented(e.targets())) checkPossible(y, t, e);
                    }
                }
            }
        }
    }

    /** What has to come: all targets of one of the demands. */
    private record Goal(List<State> targets, List<Integer> enough) {
        static Goal of(List<Edge> demands) {
            List<State> targets = demands.stream().flatMap(e -> e.targets().stream()).distinct().toList();
            return new Goal(targets, demands.stream().map(e -> e.targets().stream().mapToInt(b -> 1 << targets.indexOf(b))
                    .reduce(0, (a, b) -> a | b)).toList());
        }

        boolean isReached(int memory) {
            return enough.stream().anyMatch(m -> (memory & m) == m);
        }
    }

    private Memory entering(List<State> states) {
        List<Set<Integer>> bits = states.stream().map(s -> check.impl(List.of(s))).toList();
        return (node, memory) -> memory | bits(bits, node.entered());
    }

    private static int bits(List<Set<Integer>> bits, List<Integer> states) {
        int m = 0;
        for (int i = 0; i < bits.size(); i++) {
            if (states.stream().anyMatch(bits.get(i)::contains)) m |= 1 << i;
        }
        return m;
    }

    /** That everything ends while one part is still in {@code y}. */
    private void checkStaying(int y, List<Edge> outcomes) {
        Goal goal = Goal.of(outcomes);
        if (goal.targets().size() > 30) return; // reported with its exits
        Memory memory = entering(goal.targets());
        List<Integer> start = runs.nodes(n -> n.entered().contains(y));
        Predicate<Step> stop = s -> goal.isReached(s.memory()) || runs.nodes.get(s.node()).left() == y;
        Map<Step, Step> steps = runs.explore(start, memory, stop);
        for (Step s : steps.keySet()) {
            if (stop.test(s) || !runs.canEnd(s.node())) continue;
            Edge e = outcomes.getFirst();
            add("stay " + e.transition().iri() + " " + y, e.rule(), Severity.ERROR, e.transition(), parts.state(y), "The process can end in "
                    + Names.quoted(parts.state(y)) + ", but " + BehaviorCheck.demanded(outcomes) + " must come after it."
                    + waiting(s.node()), runs.run(steps, s));
            return;
        }
    }

    private void checkExit(int y, Transition t, List<Edge> demands, boolean known) {
        List<Integer> start = runs.nodes(n -> n.left() == y && t.equals(n.by()));
        if (start.isEmpty()) return;
        Edge e = demands.getFirst();
        Goal goal = Goal.of(demands);
        if (goal.targets().size() > 30) {
            context.notSupported(true, e.transition(), "The origin of " + BehaviorCheck.describe(e) + " has too many targets to check additional exits.");
            return;
        }
        Memory memory = entering(goal.targets());
        Predicate<Step> done = s -> goal.isReached(s.memory()) || !known && runs.nodes.get(s.node()).entered().contains(y);
        Map<Step, Step> steps = runs.explore(start, memory, done);
        String key = t.iri() + " " + e.transition().iri();
        String after = "After leaving " + Names.quoted(parts.state(y)) + " by " + Names.quoted(t);
        String what = BehaviorCheck.demanded(demands);
        for (Step s : steps.keySet()) {
            if (done.test(s) || !runs.canEnd(s.node())) continue;
            add("end " + key, e.rule(), Severity.ERROR, e.transition(), parts.state(y), after + " the process can end without " + what + "."
                    + waiting(s.node()), runs.run(steps, s));
            return;
        }
        if (runs.incomplete) return; // the way there may be among the runs left out
        Set<Step> good = runs.hopeful(steps, memory, done.negate(), done);
        List<Step> bad = steps.keySet().stream().filter(s -> !good.contains(s)).toList();
        if (bad.isEmpty()) return;
        boolean never = good.isEmpty();
        add((never ? "never " : "trapped ") + key, "B16", never && known ? Severity.ERROR : Severity.NOTE, e.transition(), parts.state(y),
                never ? after + ", " + what + " can never be reached."
                        : after + " the process can get to where " + what + " can no longer be reached.", runs.run(steps, bad.getFirst()));
    }

    /** Precedence alone demands nothing after A, but its exit must be able to lead to B. */
    private void checkPossible(int y, Transition t, Edge e) {
        List<Integer> start = runs.nodes(n -> n.left() == y && t.equals(n.by()));
        if (start.isEmpty() || runs.incomplete) return;
        Map<Step, Step> steps = runs.explore(start, (n, m) -> 0, s -> false);
        for (State b : e.targets()) {
            Set<Integer> targets = check.impl(List.of(b));
            if (steps.keySet().stream().noneMatch(s -> runs.nodes.get(s.node()).entered().stream().anyMatch(targets::contains))) {
                add("possible " + t.iri() + " " + b.iri(), "B16", Severity.ERROR, e.transition(), parts.state(y), "After leaving "
                        + Names.quoted(parts.state(y)) + " by " + Names.quoted(t) + ", " + Names.quoted(b) + " can never be reached.", List.of());
            }
        }
    }

    /** Who waits for a message that never comes. */
    private String waiting(int node) {
        List<String> all = runs.unfinished(node).stream().map(s -> Names.quoted(parts.subjects().get(parts.part(check.number(s))))
                + " stays in " + Names.quoted(s)).toList();
        return all.isEmpty() ? "" : " " + String.join(" and ", all) + " forever.";
    }

    // ---------------------------------------------------------------- what must come before

    private void checkPrecedences() {
        Map<State, List<Edge>> before = new LinkedHashMap<>();
        for (Edge e : check.edges()) {
            if (e.precedes()) e.targets().forEach(b -> before.computeIfAbsent(b, k -> new ArrayList<>()).add(e));
        }
        before.forEach((b, rules) -> {
            Set<Integer> targets = check.impl(List.of(b));
            if (targets.isEmpty() || b.isInitialState() || check.mayComeFirst(b)) return;
            if (!rules.stream().allMatch(e -> check.isImplemented(e.origins()))) return;
            Set<Integer> single = new HashSet<>();
            List<State> members = new ArrayList<>();
            for (Edge e : rules) {
                if (!e.fromGroup()) single.addAll(check.impl(e.origins()));
                else e.origins().stream().filter(s -> !members.contains(s)).forEach(members::add);
            }
            if (members.size() > 30) {
                context.notSupported(true, b, "The groups before " + Names.quoted(b) + " have too many states.");
                return;
            }
            List<Set<Integer>> bits = new ArrayList<>(List.of(single));
            members.forEach(s -> bits.add(check.impl(List.of(s))));
            List<Integer> enough = new ArrayList<>(List.of(1));
            rules.stream().filter(Edge::fromGroup).forEach(e -> enough.add(e.origins().stream()
                    .mapToInt(s -> 2 << members.indexOf(s)).reduce(0, (p, q) -> p | q)));
            Predicate<Integer> allowed = m -> enough.stream().anyMatch(n -> (m & n) == n);
            Memory memory = (node, m) -> node.left() < 0 ? m : m | bits(bits, List.of(node.left()));
            Map<Step, Step> steps = runs.explore(List.of(0), memory, s -> allowed.test(s.memory()));
            for (Step s : steps.keySet()) {
                for (int y : runs.nodes.get(s.node()).entered()) {
                    // One state for both, B and what must come before it, is fine (B11).
                    if (!targets.contains(y) || allowed.test(s.memory() | bits(bits, List.of(y)))) continue;
                    Edge e = rules.getFirst();
                    String origins = String.join(" or ", new LinkedHashSet<>(rules.stream().map(r -> BehaviorCheck.namesOf(r.origins())).toList()));
                    add("before " + b.iri(), e.rule(), Severity.ERROR, e.transition(), parts.state(y), Names.quoted(parts.state(y))
                            + " can come before " + origins + " is done.", runs.run(steps, s));
                    return;
                }
            }
        });
    }

    // ---------------------------------------------------------------- groups of states, flow restrictors

    private void checkGroupOrigins() {
        for (Edge e : check.edges()) {
            if (!e.fromGroup() || !BehaviorCheck.isFlow(e.transition()) || !check.isImplemented(e.origins())) continue;
            List<Set<Integer>> bits = e.origins().stream().map(s -> check.impl(List.of(s))).toList();
            int all = (1 << bits.size()) - 1;
            // A state without exits is never left.
            Memory visited = (node, m) -> m | (node.left() < 0 ? 0 : bits(bits, List.of(node.left())))
                    | bits(bits, node.entered().stream().filter(s -> parts.exits(s).isEmpty()).toList());
            Map<Step, Step> steps = runs.explore(List.of(0), visited, s -> false);
            if (steps.keySet().stream().noneMatch(s -> s.memory() == all)) {
                if (!runs.incomplete) {
                    add("all " + e.transition().iri(), "B13", Severity.ERROR, e.transition(), parts.subjects().getFirst(), "No run visits all of "
                            + BehaviorCheck.namesOf(e.origins()) + ", but only together they lead to " + BehaviorCheck.namesOf(e.targets()) + ".", List.of());
                }
                continue;
            }
            if (!e.triggers() || !check.isImplemented(e.targets())) continue;
            Set<Integer> members = check.impl(e.origins());
            for (State c : e.targets()) {
                Set<Integer> targets = check.impl(List.of(c));
                int done = all + 1;
                Memory memory = (node, m) -> {
                    int now = visited.after(node, m & all);
                    if (now == all && node.entered().stream().anyMatch(targets::contains)) return now | done;
                    return node.left() >= 0 && members.contains(node.left()) ? now : now | m & done;
                };
                Map<Step, Step> after = runs.explore(List.of(0), memory, s -> false);
                Predicate<Step> owing = s -> s.memory() == all;
                Step end = after.keySet().stream().filter(s -> owing.test(s) && runs.canEnd(s.node())).findFirst().orElse(null);
                if (end != null) {
                    add("group " + e.transition().iri() + " " + c.iri(), "B13", Severity.ERROR, e.transition(), parts.subjects().getFirst(), "After "
                            + BehaviorCheck.namesOf(e.origins()) + " the process can end without " + Names.quoted(c) + "."
                            + waiting(end.node()), runs.run(after, end));
                } else if (!runs.incomplete) {
                    Set<Step> good = runs.hopeful(after, memory, owing, s -> false);
                    after.keySet().stream().filter(s -> !good.contains(s)).findFirst().ifPresent(s ->
                            add("trapped " + e.transition().iri() + " " + c.iri(), "B13", Severity.NOTE, e.transition(), parts.subjects().getFirst(),
                                    "After " + BehaviorCheck.namesOf(e.origins()) + " the process can get to where it can no longer reach "
                                            + Names.quoted(c) + ".", runs.run(after, s)));
                }
            }
        }
    }

    private void checkFlowRestrictors() {
        for (Edge e : check.edges()) {
            if (e.type() != Transition.AlpsType.FLOW_RESTRICTOR) continue;
            restrict(e, e.origins(), e.targets());
            if (e.transition().values(Alps.isBiDirectional).stream().anyMatch(v -> v.equals("true") || v.equals("1"))) {
                restrict(e, e.targets(), e.origins());
            }
        }
    }

    private void restrict(Edge e, List<State> origins, List<State> targets) {
        Set<Integer> forbidden = check.impl(targets);
        for (int y : check.impl(origins)) {
            List<Integer> start = runs.nodes(n -> n.entered().contains(y));
            // At the start all parts begin at once, so any of them may be the later one.
            List<Integer> atOnce = runs.nodes.getFirst().entered();
            Integer other = atOnce.contains(y) ? atOnce.stream().filter(s -> s != y && forbidden.contains(s)).findFirst().orElse(null) : null;
            if (other != null) {
                add("restrict " + e.transition().iri() + " " + y, "B10", Severity.ERROR, e.transition(), parts.state(y), Names.quoted(parts.state(other))
                        + " can come after " + Names.quoted(parts.state(y)) + ", which a flow restrictor forbids.", List.of(0));
                continue;
            }
            Set<Integer> then = new TreeSet<>();
            for (int n : start) for (int m : runs.next(n)) then.add(m);
            Map<Step, Step> steps = runs.explore(then, (n, m) -> 0, s -> false);
            for (Step s : steps.keySet()) {
                int b = runs.nodes.get(s.node()).entered().getFirst();
                if (!forbidden.contains(b)) continue;
                Map<Step, Step> all = runs.explore(start, (n, m) -> 1, x -> false);
                Step last = all.keySet().stream().filter(x -> x.node() == s.node() && all.get(x) != null).findFirst().orElse(null);
                add("restrict " + e.transition().iri() + " " + y, "B10", Severity.ERROR, e.transition(), parts.state(y), Names.quoted(parts.state(b))
                        + " can come after " + Names.quoted(parts.state(y)) + ", which a flow restrictor forbids.",
                        last == null ? runs.run(steps, s) : runs.run(all, last));
                break;
            }
        }
    }

    private void checkReachability() {
        if (runs.incomplete) return;
        Set<Integer> reached = new HashSet<>();
        for (Node n : runs.nodes) reached.addAll(n.entered());
        for (State x : check.xStates().values()) {
            for (int y : check.impl(List.of(x))) {
                if (!reached.contains(y)) {
                    context.add("M2", Severity.WARNING, x, parts.state(y), Names.quoted(parts.state(y)) + " implements " + Names.quoted(x)
                            + ", but no run ever gets there.");
                }
            }
        }
    }
}
