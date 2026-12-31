package net.i2pm.alps.verification;

import org.junit.jupiter.api.Test;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.TreeMap;

import static net.i2pm.alps.verification.BehaviorRulesTest.broken;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Several subjects of Y share the behavior of an abstract subject of X: rules S10 and S11 of the design document. */
class SplitTest {

    /** X: A is what happens first, then B, then C. */
    private static final String ABC = "A std:t1 B; B std:t2 C";

    /**
     * An implementation. A part is {@code name: transitions}. A transition is {@code from-labels!message@partner>to} (sends),
     * {@code from-labels?message@partner>to} (receives) or {@code from-labels>to}. The first state is the initial one,
     * names ending with K are end states, and A, B, C and F (with digits) implement the states of X.
     */
    private static String parts(String extra, String... parts) {
        Set<String> contents = new LinkedHashSet<>();
        Set<String> types = new LinkedHashSet<>();
        StringBuilder sb = new StringBuilder();
        int count = 0;
        for (String part : parts) {
            String name = part.substring(0, part.indexOf(':'));
            contents.add("y:" + name);
            sb.append("y:%1$s a s:FullySpecifiedSubject ; s:containsBaseBehavior y:%1$sB .\ny:%1$sB a s:SubjectBaseBehavior .\n".formatted(name));
            if (!extra.contains("y:" + name + " a:implements")) sb.append("y:%s a:implements x:P .\n".formatted(name));
            Map<String, String> states = new TreeMap<>();
            String first = null;
            for (String t : part.substring(part.indexOf(':') + 1).strip().split("\\s+")) {
                String[] ends = t.split(">");
                String[] left = ends[0].split("[!?]");
                String[] from = left[0].split("-");
                String kind = ends[0].contains("!") ? "Send" : ends[0].contains("?") ? "Receive" : "Do";
                if (first == null) first = from[0];
                states.merge(from[0], kind, (a, b) -> a.equals("Do") ? b : a);
                states.putIfAbsent(ends[1], "Do");
                String id = "T" + count++;
                sb.append("y:%sB s:contains y:%s .\ny:%s a s:%sTransition ; s:hasSourceState y:%s ; s:hasTargetState y:%s .\n"
                        .formatted(name, id, id, kind, from[0], ends[1]));
                if (from.length > 1) for (String l : from[1].split(",")) sb.append("y:%s a:implements x:%s .\n".formatted(id, l));
                if (left.length > 1) {
                    String[] m = left[1].split("@");
                    boolean sends = kind.equals("Send");
                    sb.append("y:%1$s s:hasTransitionCondition y:%1$sC . y:%1$sC a s:%2$sTransitionCondition ; s:%3$s y:%4$s ; s:%5$s y:%6$s .\n"
                            .formatted(id, kind, sends ? "requiresSendingOfMessage" : "requiresReceptionOfMessage", m[0],
                                    sends ? "requiresMessageSentTo" : "requiresMessageSentFrom", m[1]));
                    sb.append("y:%s a s:MessageSpecification .\n".formatted(m[0]));
                    String e = "y:X_%s_%s_%s".formatted(sends ? name : m[1], sends ? m[1] : name, m[0]);
                    sb.append("%s a s:MessageExchange ; s:hasSender y:%s ; s:hasReceiver y:%s ; s:hasMessageType y:%s .\n"
                            .formatted(e, sends ? name : m[1], sends ? m[1] : name, m[0]));
                    contents.addAll(List.of(e, "y:" + m[0], "y:" + m[1]));
                    if (List.of(parts).stream().noneMatch(p -> p.startsWith(m[1] + ":")) && !extra.contains("y:" + m[1] + " a ")) {
                        types.add("y:%s a s:InterfaceSubject .\n".formatted(m[1]));
                    }
                }
            }
            String initial = first;
            states.forEach((s, kind) -> {
                sb.append("y:%sB s:contains y:%s .\ny:%s a s:%sState %s %s .\n".formatted(name, s, s, kind,
                        s.equals(initial) ? ", s:InitialStateOfBehavior" : "", s.endsWith("K") ? ", s:EndState" : ""));
                if (s.matches("[ABCF]\\d*K?")) sb.append("y:%s a:implements x:%s .\n".formatted(s, s.charAt(0)));
            });
        }
        return "y:Y a s:PASSProcessModel ; s:contains %s .\n".formatted(String.join(" , ", contents)) + String.join("", types) + sb + extra;
    }

    private static VerificationReport verify(String rules, String extra, String... parts) {
        return Models.verify(Models.spec(rules, ""), parts(extra, parts));
    }

    private static void check(String expected, String rules, String... parts) {
        VerificationReport report = verify(rules, "", parts);
        assertEquals(expected, broken(report), report.toString());
    }

    private static boolean warns(VerificationReport report) {
        return report.findings(Severity.WARNING).stream().anyMatch(f -> f.rule().equals("S11"));
    }

    // ---------------------------------------------------------------- the situations of the design document

    /** The clerks: A is receiving the order, B the check, C the invoice. */
    @Test
    void handingOver() {
        String clerk1 = "P: A-t1?Order@Customer>B B-t2>H H!Done@Q>PK";
        check("valid", ABC, clerk1, "Q: W?Done@P>C C!Invoice@Customer>QK");
        // It does not wait.
        check("B7", ABC, clerk1, "Q: C!Invoice@Customer>QK");
        check("B7", ABC, clerk1, "Q: W?Done@P>C W>C C!Invoice@Customer>QK");
        // On one way nobody tells it.
        check("B7", ABC, "P: A-t1?Order@Customer>B B-t2>H B-t2>PK H!Done@Q>PK", "Q: W?Done@P>C C!Invoice@Customer>QK");
        // Told too early.
        check("B7", ABC, "P: A-t1?Order@Customer>H H!Done@Q>B B-t2>PK", "Q: W?Done@P>C C!Invoice@Customer>QK");
        // What one part does forever does not keep the other from its mistakes.
        check("B7", "A std:t1 B", "P: L1>L2 L2>L1", "Q: W>A W>B A-t1>B B>QK");
        // It waits for another message.
        check("B7", ABC, clerk1, "Q: W?Other@P>C C!Invoice@Customer>QK");
    }

    @Test
    void theExampleRunNamesTheSubjects() {
        VerificationReport r = verify(ABC, "", "P: A-t1>B B-t2>PK", "Q: W?Done@P>C C>QK");
        assertTrue(r.toString().contains("\"Q\" stays in \"W\" forever"), r.toString());
        assertTrue(r.toString().contains("P: A -> Q: W -> P: B -> P: PK"), r.toString());
    }

    @Test
    void onlyOneOfTheRules() {
        // Trigger: B may also come before A, but then it must come again.
        check("valid", "A trigger:t1 B", "P: A-t1>H H!Done@Q>PK", "Q: W?Done@P>B B>QK");
        check("B5", "A trigger:t1 B", "P: A-t1>H H!Done@Q>PK", "Q: B>QK");
        check("valid", "A prec:t1 B", "P: S>A A-t1>H H!Done@Q>PK S>PK", "Q: W?Done@P>B B>QK");
        check("B6", "A prec:t1 B", "P: S>A A-t1>H H!Done@Q>PK S>L L!Done@Q>PK", "Q: W?Done@P>B B>QK");
        check("valid", "A restrict:r B", "P: W?Done@Q>A A>PK", "Q: B>H H!Done@P>QK");
        check("B10", "A restrict:r B", "P: A>PK", "Q: B>QK");
        check("B10", "A restrict:r B", "P: W?Done@Q>A A>H2 H2!Again@Q>PK", "Q: B>H H!Done@P>W2 W2?Again@P>B2 B2>QK");
        // Told when A begins, not when it is done.
        check("B6", "A prec:t1 B", "P: S>H H!Done@Q>A A-t1>PK", "Q: W?Done@P>B B>QK");
        // Groups: C only after both, in any order.
        String both = "{A,B} std:t1 C";
        check("valid", both, "P: A-t1>H H!Done@Q>PK", "Q: B>W W?Done@P>C C>QK");
        check("B13", both, "P: A-t1>PK", "Q: B>C C>QK");
        check("B12", "A std:t1 {B,C}", "P: A-t1>H H!Done@Q>PK", "Q: W?Done@P>B B>QK V>C C>QK");
        check("valid", "A std:t1 {B,C}", "P: A-t1>H H!Done@Q>B B>PK", "Q: W?Done@P>C C>QK");
    }

    @Test
    void aFinalTransitionCannotBeSplit() {
        check("B9", "A final:t1 B", "P: A-t1>H H!Done@Q>PK", "Q: W?Done@P>B B>QK");
        check("valid", "A final:t1 B; B std:t2 C", "P: A-t1>B B-t2>H H!Done@Q>PK", "Q: W?Done@P>C C>QK");
    }

    @Test
    void additionalExits() {
        String q = "Q: W?Done@P>B B>QK";
        check("valid", "A std:t1 B", "P: A-t1>H A>D D!Done@Q>PK H!Done@Q>PK", q);
        check("valid", "A std:t1 B", "P: A-t1>H A>D D>A H!Done@Q>PK", q);
        check("B7", "A std:t1 B", "P: A-t1>H A>PK H!Done@Q>PK", q);
        // A part that waits forever in A.
        check("B7", "A std:t1 B", "P: A-t1?Never@Q>H H!Done@Q>PK", q);
    }

    @Test
    void threeParts() {
        String p = "P: A-t1>H H!Done@Q>PK";
        check("valid", ABC, p, "Q: W?Done@P>B B-t2>I I!Checked@R>QK", "R: V?Checked@Q>C C>RK");
        check("B7", ABC, p, "Q: W?Done@P>B B-t2>QK", "R: V?Done@P>C C>RK");
        check("B7", ABC, "P: A-t1>H H!Done@Q>H2 H2!Done@R>PK", "Q: W?Done@P>B B-t2>QK", "R: V?Done@P>C C>RK");
    }

    /** What a part is told through a subject outside may be right, so it is only a warning. */
    @Test
    void throughAnotherSubject() {
        String clerk1 = "P: A-t1?Order@Customer>B B-t2>H H!Checked@Warehouse>PK";
        String clerk2 = "Q: W?Go@Warehouse>C C!Invoice@Customer>QK";
        VerificationReport r = verify(ABC, "", clerk1, clerk2);
        assertEquals("valid", broken(r), r.toString());
        assertTrue(warns(r), r.toString());
        // The message comes some steps before the invoice.
        r = verify(ABC, "", clerk1, "Q: W?Go@Warehouse>V V>C C!Invoice@Customer>QK");
        assertEquals("valid", broken(r), r.toString());
        assertTrue(warns(r), r.toString());
        // Through two of them.
        String chain = "y:Z a s:MessageExchange ; s:hasSender y:Warehouse ; s:hasReceiver y:Shop ; s:hasMessageType y:Go . y:Y s:contains y:Z .\n";
        r = verify(ABC, chain, clerk1, "Q: W?Go@Shop>C C!Invoice@Customer>QK");
        assertEquals("valid", broken(r), r.toString());
        assertTrue(warns(r), r.toString());
        // The one it hears from cannot know.
        check("B7", ABC, clerk1, "Q: W?Go@Shop>C C!Invoice@Customer>QK");
        // It does not need the message to go on.
        check("B7", ABC, clerk1, "Q: W?Go@Warehouse>C W>C C!Invoice@Customer>QK");
        // Told before the check.
        check("B7", ABC, "P: A-t1?Order@Customer>H H!Checked@Warehouse>B B-t2>PK", clerk2);
        // No warning if the order does not depend on it.
        r = verify(ABC, "", "P: A-t1?Order@Customer>B B-t2>H H!Checked@Warehouse>H2 H2!Done@Q>PK",
                "Q: W?Go@Warehouse>V V?Done@P>C C!Invoice@Customer>QK");
        assertEquals("valid", broken(r), r.toString());
        assertTrue(!warns(r), r.toString());
    }

    /** If both parts receive the order themselves, the rules apply to both. */
    @Test
    void bothReceiveTheOrder() {
        String rules = "A std:t1 B; B std:t2 C";
        String clerk1 = "P: A-t1?Order@Customer>B B-t2>H H!Confirmed@Customer>H2 H2!Done@Q>PK";
        check("B7", rules, clerk1, "Q: A2-t1?Order@Customer>C C!Invoice@Customer>QK");
        // Clerk 2 waits, but may receive its order after the check.
        check("B7", rules, clerk1, "Q: A2-t1?Order@Customer>W W?Done@P>C C!Invoice@Customer>QK");
        check("valid", rules, clerk1, "Q: A2-t1?Order@Customer>B2 B2-t2>W W?Done@P>C C!Invoice@Customer>QK");
    }

    @Test
    void guardedSubjectsAreNotSplit() {
        String x = Models.spec("A std:t1 B", "") + Models.specGuard("XG", "F std:g1 R", "A");
        String y = parts("", "P: A-t1>H H!Done@Q>PK", "Q: W?Done@P>B B>QK");
        assertEquals("S10", broken(Models.verify(x, y)));
        // A guard only Y has can change what the parts do together.
        String own = "y:P s:containsBehavior y:G . y:G a s:GuardBehavior ; s:hasInitialState y:G1 ; s:contains y:G1 , y:G2 , y:GT .\n"
                + "y:G1 a s:DoState . y:G2 a s:DoState , s:EndState . y:GT a s:DoTransition ; s:hasSourceState y:G1 ; s:hasTargetState y:G2 .\n";
        VerificationReport r = verify("A std:t1 B", own, "P: A-t1>H H!Done@Q>PK", "Q: W?Done@P>B B>QK");
        assertEquals("not fully checked", broken(r), r.toString());
        // Unless it always returns.
        r = verify("A std:t1 B", own.replace("s:DoState , s:EndState", "s:GenericReturnToOriginReference"), "P: A-t1>H H!Done@Q>PK",
                "Q: W?Done@P>B B>QK");
        assertEquals("valid", broken(r), r.toString());
        // Unless the specification forbids additional guards (B25).
        for (String place : new String[] {"P", "PB", "A"}) {
            r = Models.verify(x.substring(0, x.indexOf("x:P s:containsBehavior")) + "x:" + place + " a:additionalGuardsAllowed false .\n",
                    parts(own.replace("s:DoState , s:EndState", "s:GenericReturnToOriginReference"), "P: A-t1>H H!Done@Q>PK", "Q: W?Done@P>B B>QK"));
            assertEquals("B25", broken(r), r.toString());
        }
    }

    /** Services that start again: any number of messages can wait between the parts. */
    @Test
    void endlesslyManyMessages() {
        check("valid", "A std:t1 B", "P: S>A A-t1>H H!Done@Q>S S>PK", "Q: WK?Done@P>B B>WK");
        check("B7", "A std:t1 B", "P: S>A A-t1>H H!Done@Q>S S>PK", "Q: WK?Done@P>B B>WK WK>B");
        // Three messages that nobody takes do not stop the sender.
        check("valid", "A std:t1 B", "P: A-t1>L1 L1!One@Q>L2 L2!One@Q>L3 L3!One@Q>B B>PK", "Q: W>QK");
        // Three messages may wait, and Q takes exactly three.
        String p = "P: L1!One@Q>L2 L2!One@Q>L3 L3!One@Q>A A-t1>H H!Done@Q>PK";
        check("valid", "A prec:t1 B", p, "Q: W1?One@P>W2 W2?One@P>W3 W3?One@P>W4 W4?Done@P>B B>QK");
        // A fourth one never comes, but the verifier only knows "two or more". So it must not say valid or not valid.
        check("not fully checked", "A prec:t1 B", p, "Q: W1?One@P>W2 W2?One@P>W3 W3?One@P>W4 W4?One@P>B B>QK W4?Done@P>B");
    }

    @Test
    void groupsOfYAsParts() {
        String group = "y:G a a:SubjectGroup ; a:implements x:P ; s:contains y:P , y:Q . y:Y s:contains y:G .\n";
        String p = "P: A-t1>H H!Done@Q>PK";
        String own = "# y:P a:implements y:Q a:implements\n";
        VerificationReport r = verify("A std:t1 B", group + own, p, "Q: W?Done@P>B B>QK");
        assertEquals("valid", broken(r), r.toString());
        r = verify("A std:t1 B", group + own, p, "Q: B>QK");
        assertEquals("B7", broken(r), r.toString());
        // Sent to a group: the other part may get it, or somebody else.
        String mixed = "y:M a a:SubjectGroup ; s:contains y:Q , y:Z . y:Z a s:InterfaceSubject . y:Y s:contains y:M , y:Z .\n";
        r = verify("A std:t1 B", mixed, "P: A-t1>H H!Done@M>PK", "Q: W?Done@P>B B>QK");
        assertEquals("B7", broken(r), r.toString());
    }

    @Test
    void subClassesOfMessagesFit() {
        VerificationReport r = verify("A std:t1 B", "y:Special rdfs:subClassOf y:Done .\n", "P: A-t1>H H!Special@Q>PK", "Q: W?Done@P>B B>QK");
        assertEquals("valid", broken(r), r.toString());
    }

    // ---------------------------------------------------------------- random models

    /** One part alone must give the same result as the check of a single subject. */
    @Test
    @RandomModels
    void onePartIsLikeASingleSubject() {
        Random random = new Random(20261229);
        String[] kinds = {"std", "trigger", "prec", "restrict"};
        int valid = 0;
        int compared = 0;
        for (int round = 0; round < 900; round++) {
            List<String> rules = new ArrayList<>();
            List<String> behavior = new ArrayList<>(List.of("S>A"));
            String[] names = {"A", "B", "C"};
            for (int i = 0; i < 1 + random.nextInt(3); i++) {
                String kind = kinds[random.nextInt(kinds.length)];
                String from = names[random.nextInt(3)];
                String to = names[random.nextInt(3)];
                rules.add(from + " " + kind + ":t" + i + " " + to);
                if (!kind.equals("restrict")) behavior.add(from + "-t" + i + ">" + (random.nextInt(3) == 0 ? "D" : to));
            }
            String[] all = {"A", "B", "C", "D", "EK"};
            behavior.add("D>" + all[random.nextInt(5)]);
            for (int i = 0; i < 1 + random.nextInt(4); i++) behavior.add(all[random.nextInt(4)] + ">" + all[random.nextInt(5)]);
            for (String n : names) if (random.nextInt(3) > 0) behavior.add(n + ">EK");
            String part = "P: " + String.join(" ", behavior);
            String x = Models.spec(String.join(";", rules), "");
            VerificationReport single = Models.verify(x, parts("", part));
            // An error at a state that no run reaches is only a warning for several parts.
            if (single.toString().contains("no run ever gets there")) continue;
            compared++;
            VerificationReport joint = Models.verify(x, parts("# y:P a:implements\n"
                    + "y:G a a:SubjectGroup ; a:implements x:P ; s:contains y:P . y:Y s:contains y:G .\n", part));
            assertEquals(broken(single), broken(joint), rules + "\n" + part + "\n" + single + "\n" + joint);
            if (broken(single).equals("valid")) valid++;
        }
        assertTrue(valid > 20 && valid < compared - 20 && compared > 200, valid + " of " + compared);
    }

    /** Random pairs of parts, compared with a simple simulation of all their runs that knows nothing of the verifier. */
    @Test
    @RandomModels
    void randomPairsLikeASimulation() {
        Random random = new Random(7);
        int valid = 0;
        for (int round = 0; round < 1500; round++) {
            // A and B are done by anyone, in between the two exchange messages.
            List<List<String>> steps = List.of(new ArrayList<>(), new ArrayList<>());
            steps.get(random.nextInt(4) == 0 ? 1 : 0).add("A");
            steps.get(random.nextInt(4) == 0 ? 0 : 1).add("B");
            for (int m = 0; m < 1 + random.nextInt(3); m++) {
                int from = random.nextInt(4) == 0 ? 1 : 0;
                List<String> sender = steps.get(from);
                List<String> receiver = steps.get(1 - from);
                sender.add(random.nextInt(sender.size() + 1), "!m" + m);
                if (random.nextInt(5) > 0) receiver.add(random.nextInt(receiver.size() + 1), "?m" + m);
            }
            // Steps that nobody else notices.
            for (int d = random.nextInt(4); d > 0; d--) {
                List<String> some = steps.get(random.nextInt(2));
                some.add(random.nextInt(some.size() + 1), "");
            }
            String[] parts = {part("P", "Q", steps.get(0), random), part("Q", "P", steps.get(1), random)};
            VerificationReport r = verify("A std:t1 B", "", parts);
            String expected = Simulation.isKept(parts) ? "valid" : "B7";
            assertEquals(expected, broken(r), String.join("\n", parts) + "\n" + r);
            if (expected.equals("valid")) valid++;
        }
        assertTrue(valid > 100 && valid < 1400, "valid: " + valid);
    }

    /** A chain of steps where some can be skipped, so that not every run is the same. */
    private static String part(String name, String other, List<String> steps, Random random) {
        List<String> states = new ArrayList<>(List.of(name + "0"));
        for (int i = 0; i < steps.size(); i++) states.add(steps.get(i).matches("[AB]") ? steps.get(i) : name + (i + 1));
        states.add(name + "K");
        List<String> result = new ArrayList<>(List.of(states.get(0) + ">" + states.get(1)));
        for (int i = 0; i < steps.size(); i++) {
            String step = steps.get(i);
            String label = step.equals("A") ? "-t1" : "";
            result.add(states.get(i + 1) + label + (step.matches("[AB]?") ? "" : step + "@" + other) + ">" + states.get(i + 2));
            // Another way around the next step, but never around A or B alone from A: that would be an additional exit.
            if (random.nextInt(5) == 0 && i + 3 < states.size() && !step.equals("A")) {
                result.add(states.get(i + 1) + ">" + states.get(i + 3));
            }
        }
        return name + ": " + String.join(" ", result);
    }

    /** Plays all runs of two parts and looks at each for itself: B only after A is done, and after A, B comes. */
    private static final class Simulation {
        private record Now(String p, String q, List<String> waiting, boolean done, boolean owed) { }

        static boolean isKept(String[] parts) {
            List<String[]> moves = new ArrayList<>();
            for (String part : parts) {
                for (String t : part.substring(3).split(" ")) {
                    String from = t.substring(0, t.indexOf('>')).replaceAll("[-!?].*", "");
                    String message = t.replaceAll("^[^!?>]*", "").replaceAll("[@>].*", "");
                    moves.add(new String[] {part.substring(0, 1), from, message, t.substring(t.indexOf('>') + 1)});
                }
            }
            Deque<Now> todo = new ArrayDeque<>(List.of(new Now("P0", "Q0", List.of(), false, false)));
            Set<Now> seen = new HashSet<>(todo);
            while (!todo.isEmpty()) {
                Now now = todo.poll();
                boolean moved = false;
                for (String[] m : moves) {
                    boolean isP = m[0].equals("P");
                    if (!(isP ? now.p() : now.q()).equals(m[1])) continue;
                    List<String> waiting = new ArrayList<>(now.waiting());
                    if (m[2].startsWith("!")) waiting.add(m[2].substring(1));
                    if (m[2].startsWith("?") && !waiting.remove(m[2].substring(1))) continue;
                    waiting.sort(null);
                    moved = true;
                    boolean done = now.done() || m[1].equals("A");
                    boolean owed = now.owed() || m[1].equals("A");
                    if (m[3].equals("B")) {
                        if (!done) return false;
                        owed = false;
                    }
                    Now then = new Now(isP ? m[3] : now.p(), isP ? now.q() : m[3], waiting, done, owed);
                    if (seen.add(then)) todo.add(then);
                }
                // Nobody can go on: the process is over. Whoever is still in A owes B, too.
                if (!moved && (now.owed() || now.p().equals("A") || now.q().equals("A"))) return false;
            }
            return true;
        }
    }
}
