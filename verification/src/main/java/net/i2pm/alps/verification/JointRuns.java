package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.Transition;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Predicate;

/**
 * The runs of several subjects that work together, as a graph (rule S11). A situation is the state each of them is in
 * and the messages between them that wait in an input pool. A node of the graph is a step that led to a situation: one
 * subject left a state and entered the next one.
 */
final class JointRuns {

    /** More steps than this would take too long. */
    private static final int MAX_NODES = 150_000;
    /** So many equal messages may wait; see {@link #unbounded}. */
    private static final int MAX_WAITING = 2;

    /** What the graph is built from. The states of all parts are numbered together. */
    interface Parts {
        List<Subject> subjects();
        State state(int number);
        int part(int number);
        int initial(int part);
        List<Transition> exits(int number);
        int target(Transition t);
        /** Whether a state implements one of X. */
        boolean matters(int number);
        /** Whether a message can be received as another one. */
        boolean fits(PassElement sent, PassElement expected);
        /** Whether X itself says when this message comes. */
        boolean isInSpecification(Transition receive);
        /** Message exchanges of Y, for every subject in a group. */
        List<Exchange> exchanges();
    }

    /** A step. {@code left} and {@code by} are missing for the start, where every part enters its first state. */
    record Node(int situation, List<Integer> entered, int left, Transition by) { }

    record Step(int node, int memory) { }

    interface Memory {
        int after(Node node, int memory);
    }

    /** Messages of one kind from one part to another. */
    private record Channel(int from, int to, PassElement message) { }

    /** That a part tells something to a subject outside. */
    private record News(int from, String outsider) { }

    private record Situation(int[] values) {
        @Override
        public boolean equals(Object o) {
            return o instanceof Situation s && Arrays.equals(values, s.values);
        }

        @Override
        public int hashCode() {
            return Arrays.hashCode(values);
        }
    }

    private final Parts parts;
    private final int count;
    /** If true, two waiting messages stand for two or more. This allows all possible runs and maybe others. */
    private final boolean unbounded;
    /** If true, what comes from outside may have to wait until another part has sent something there. */
    private final boolean afterNews;

    private final List<Channel> channels = new ArrayList<>();
    private final List<News> news = new ArrayList<>();
    private final Map<Transition, Integer> conditions = new HashMap<>();
    private final Map<Integer, Boolean> aside = new HashMap<>();
    /** Subjects outside through which one part may have to wait for another. */
    final Set<Subject> informed = new LinkedHashSet<>();

    private final Map<Situation, Integer> numbers = new HashMap<>();
    private final List<Situation> situations = new ArrayList<>();
    private final List<int[]> next = new ArrayList<>();
    private final List<Boolean> ends = new ArrayList<>();
    final List<Node> nodes = new ArrayList<>();
    private final Map<List<Object>, Integer> nodeNumbers = new HashMap<>();
    private Map<Step, Step> before;
    /** Whether runs were left out, because too many messages were waiting. */
    boolean incomplete;
    boolean tooLarge;

    JointRuns(Parts parts, boolean unbounded, boolean afterNews) {
        this.parts = parts;
        this.count = parts.subjects().size();
        this.unbounded = unbounded;
        this.afterNews = afterNews;
        readMessages();
        int[] start = new int[count + channels.size() + 1];
        for (int p = 0; p < count; p++) start[p] = parts.initial(p);
        List<Integer> first = new ArrayList<>();
        for (int p = 0; p < count; p++) first.add(start[p]);
        nodes.add(new Node(situation(start), List.copyOf(first), -1, null));
        for (int s = 0; s < situations.size() && !tooLarge; s++) expand(s);
        if (!tooLarge) before = explore(List.of(0), (n, m) -> 0, s -> false);
    }

    // ---------------------------------------------------------------- messages

    /** The parts a transition can exchange its message with; -1 stands for everybody outside. */
    private Set<Integer> partners(Transition t, int self) {
        Set<Integer> result = new LinkedHashSet<>();
        if (t.partner().isEmpty()) {
            result.add(-1);
            if (t.kind() == Transition.Kind.RECEIVE) for (int p = 0; p < count; p++) result.add(p);
        } else {
            Set<Subject> all = Groups.content(t.partner().get());
            if (all.isEmpty()) all = Set.of(t.partner().get());
            for (Subject s : all) {
                if (!Groups.isGroup(s) || s.members().isEmpty()) result.add(parts.subjects().indexOf(s));
            }
        }
        if (result.remove(self)) result.add(-1);
        return result;
    }

    private void readMessages() {
        List<Transition> receives = new ArrayList<>();
        List<Integer> receivers = new ArrayList<>();
        Set<Integer> seen = new LinkedHashSet<>();
        Deque<Integer> todo = new ArrayDeque<>();
        for (int p = 0; p < count; p++) {
            seen.add(parts.initial(p));
            todo.add(parts.initial(p));
        }
        while (!todo.isEmpty()) {
            int state = todo.poll();
            int self = parts.part(state);
            for (Transition t : parts.exits(state)) {
                if (seen.add(parts.target(t))) todo.add(parts.target(t));
                if (t.kind() == Transition.Kind.SEND) {
                    for (int p : partners(t, self)) {
                        if (p >= 0) {
                            if (channel(self, p, t.messageType().orElse(null)) < 0) {
                                channels.add(new Channel(self, p, t.messageType().orElse(null)));
                            }
                        } else {
                            for (String outsider : outsiders(t)) {
                                if (!news.contains(new News(self, outsider))) news.add(new News(self, outsider));
                            }
                        }
                    }
                } else if (t.kind() == Transition.Kind.RECEIVE && partners(t, self).contains(-1)) {
                    receives.add(t);
                    receivers.add(self);
                }
            }
        }
        if (news.size() > 31) return; // then everything may come from outside at any time
        for (int i = 0; i < receives.size(); i++) {
            Transition t = receives.get(i);
            if (t.partner().isEmpty() || parts.isInSpecification(t)) continue;
            int needed = 0;
            for (int n = 0; n < news.size(); n++) {
                if (news.get(n).from() == receivers.get(i)) continue;
                Set<String> reached = reachedFrom(news.get(n).outsider());
                if (outsiders(t).stream().anyMatch(reached::contains)) needed |= 1 << n;
            }
            if (needed != 0) {
                conditions.put(t, needed);
                informed.add(t.partner().get());
            }
        }
    }

    private boolean isPart(PassElement s) {
        return parts.subjects().stream().anyMatch(p -> p.equals(s));
    }

    private Set<String> outsiders(Transition t) {
        Set<String> result = new LinkedHashSet<>();
        t.partner().ifPresent(s -> {
            if (!isPart(s)) result.add(s.iri());
            Groups.content(s).stream().filter(c -> !isPart(c)).forEach(c -> result.add(c.iri()));
        });
        return result;
    }

    /** Everybody outside who may learn of something this subject was told. */
    private Set<String> reachedFrom(String outsider) {
        Set<String> result = new LinkedHashSet<>(Set.of(outsider));
        for (boolean more = true; more; ) {
            more = false;
            for (Exchange e : parts.exchanges()) {
                if (result.contains(e.sender().iri()) && !isPart(e.receiver())) more |= result.add(e.receiver().iri());
            }
        }
        return result;
    }

    private int channel(int from, int to, PassElement message) {
        return channels.indexOf(new Channel(from, to, message));
    }

    // ---------------------------------------------------------------- building

    private int situation(int[] values) {
        return numbers.computeIfAbsent(new Situation(values), s -> {
            situations.add(s);
            return situations.size() - 1;
        });
    }

    private void expand(int number) {
        int[] now = situations.get(number).values();
        List<Integer> steps = new ArrayList<>();
        boolean end = true;
        for (int p = 0; p < count; p++) {
            if (!isAside(now[p])) continue;
            Transition t = parts.exits(now[p]).getFirst();
            next.add(new int[] {node(moved(now, p, t), now[p], t)});
            ends.add(false);
            tooLarge |= nodes.size() > MAX_NODES;
            return;
        }
        for (int p = 0; p < count; p++) {
            int state = now[p];
            int before = steps.size();
            boolean mustGoOn = false; // a message for it is waiting
            boolean open = false;     // what it waits for may still come, or was left out
            for (Transition t : parts.exits(state)) {
                switch (t.kind()) {
                    case SEND -> {
                        for (int partner : partners(t, p)) {
                            int[] then = moved(now, p, t);
                            if (partner >= 0) {
                                int c = count + channel(p, partner, t.messageType().orElse(null));
                                if (then[c] < MAX_WAITING) {
                                    then[c]++;
                                } else if (!unbounded) {
                                    incomplete = true;
                                    open = true;
                                    continue;
                                }
                            } else if (afterNews && news.size() <= 31) {
                                for (String outsider : outsiders(t)) then[then.length - 1] |= 1 << news.indexOf(new News(p, outsider));
                            }
                            steps.add(node(then, state, t));
                        }
                    }
                    case RECEIVE -> {
                        Set<Integer> partners = partners(t, p);
                        for (int c = 0; c < channels.size(); c++) {
                            Channel channel = channels.get(c);
                            if (channel.to() != p || now[count + c] == 0 || !partners.contains(channel.from())
                                    || !parts.fits(channel.message(), t.messageType().orElse(null))) continue;
                            mustGoOn = true;
                            int[] then = moved(now, p, t);
                            then[count + c]--;
                            steps.add(node(then, state, t));
                            if (unbounded && now[count + c] == MAX_WAITING) steps.add(node(moved(now, p, t), state, t));
                        }
                        if (partners.contains(-1)) {
                            int needed = afterNews ? conditions.getOrDefault(t, 0) : 0;
                            if (needed == 0 || (now[now.length - 1] & needed) != 0) steps.add(node(moved(now, p, t), state, t));
                            else open = true;
                        }
                    }
                    default -> steps.add(node(moved(now, p, t), state, t));
                }
            }
            boolean stuck = steps.size() == before && !open;
            end &= stuck || parts.state(state).isEndState() && !mustGoOn;
        }
        next.add(steps.stream().distinct().mapToInt(Integer::intValue).toArray());
        ends.add(end);
        tooLarge |= nodes.size() > MAX_NODES;
    }

    /**
     * Whether a part is in a state where only one thing can happen, which matters neither to X nor to the other parts. Then
     * it makes no difference when it happens, and only the runs where it happens at once are followed.
     */
    private boolean isAside(int state) {
        return aside.computeIfAbsent(state, s -> {
            // Not in a circle of such states: the others would never get their turn.
            Set<Integer> seen = new LinkedHashSet<>();
            for (int now = s; isAsideAlone(now); now = parts.target(parts.exits(now).getFirst())) {
                if (!seen.add(now)) return false;
            }
            return !seen.isEmpty();
        });
    }

    private boolean isAsideAlone(int state) {
        List<Transition> exits = parts.exits(state);
        if (exits.size() != 1 || parts.state(state).isEndState() || parts.matters(state) || parts.matters(parts.target(exits.getFirst()))) return false;
        Transition t = exits.getFirst();
        boolean message = t.kind() == Transition.Kind.SEND || t.kind() == Transition.Kind.RECEIVE;
        // What is told outside, or awaited from there, matters if others may depend on it.
        return !message || partners(t, parts.part(state)).equals(Set.of(-1))
                && !(afterNews && (t.kind() == Transition.Kind.SEND || conditions.containsKey(t)));
    }

    private int[] moved(int[] now, int part, Transition t) {
        int[] then = now.clone();
        then[part] = parts.target(t);
        return then;
    }

    private int node(int[] then, int left, Transition by) {
        int s = situation(then);
        return nodeNumbers.computeIfAbsent(List.of(s, by), k -> {
            nodes.add(new Node(s, List.of(parts.target(by)), left, by));
            return nodes.size() - 1;
        });
    }

    // ---------------------------------------------------------------- searching

    int[] next(int node) {
        return next.get(nodes.get(node).situation());
    }

    /** Whether everything can stop here: every part is in an end state or waits for a message that never comes. */
    boolean canEnd(int node) {
        return ends.get(nodes.get(node).situation());
    }

    /** The parts that are not in an end state after a step. */
    List<State> unfinished(int node) {
        List<State> result = new ArrayList<>();
        for (int p = 0; p < count; p++) {
            State s = parts.state(situations.get(nodes.get(node).situation()).values()[p]);
            if (!s.isEndState()) result.add(s);
        }
        return result;
    }

    List<Integer> nodes(Predicate<Node> wanted) {
        List<Integer> result = new ArrayList<>();
        for (int n = 0; n < nodes.size(); n++) if (wanted.test(nodes.get(n))) result.add(n);
        return result;
    }

    /** All steps from these on, each with the one before it. The memory of the first ones starts with 0. */
    Map<Step, Step> explore(Collection<Integer> from, Memory memory, Predicate<Step> stop) {
        Map<Step, Step> result = new LinkedHashMap<>();
        Deque<Step> todo = new ArrayDeque<>();
        for (int n : from) {
            Step s = new Step(n, memory.after(nodes.get(n), 0));
            if (!result.containsKey(s)) {
                result.put(s, null);
                todo.add(s);
            }
        }
        while (!todo.isEmpty()) {
            Step s = todo.poll();
            if (stop.test(s)) continue;
            for (int n : next(s.node())) {
                Step t = new Step(n, memory.after(nodes.get(n), s.memory()));
                if (!result.containsKey(t)) {
                    result.put(t, s);
                    todo.add(t);
                }
            }
        }
        return result;
    }

    /** The steps from which a step can be reached that owes nothing. */
    Set<Step> hopeful(Map<Step, Step> steps, Memory memory, Predicate<Step> owing, Predicate<Step> stop) {
        Map<Step, List<Step>> back = new HashMap<>();
        Set<Step> good = new LinkedHashSet<>();
        for (Step s : steps.keySet()) {
            if (!owing.test(s)) good.add(s);
            if (stop.test(s)) continue;
            for (int n : next(s.node())) {
                back.computeIfAbsent(new Step(n, memory.after(nodes.get(n), s.memory())), k -> new ArrayList<>()).add(s);
            }
        }
        Deque<Step> todo = new ArrayDeque<>(good);
        while (!todo.isEmpty()) {
            for (Step s : back.getOrDefault(todo.poll(), List.of())) if (good.add(s)) todo.add(s);
        }
        return good;
    }

    /** The run from the very start to a step found by {@link #explore}. */
    List<Integer> run(Map<Step, Step> steps, Step end) {
        java.util.LinkedList<Integer> run = new java.util.LinkedList<>();
        Step first = end;
        for (Step s = end; s != null; s = steps.get(s)) {
            run.addFirst(s.node());
            first = s;
        }
        for (Step s = before.get(new Step(first.node(), 0)); s != null; s = before.get(s)) run.addFirst(s.node());
        return List.copyOf(run);
    }
}
