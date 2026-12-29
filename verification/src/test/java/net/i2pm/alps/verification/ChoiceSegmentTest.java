package net.i2pm.alps.verification;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import static net.i2pm.alps.verification.BehaviorRulesTest.broken;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Choice segments: rules H1 to H6 of the design document. */
class ChoiceSegmentTest {

    /**
     * The choice segment Z with paths like {@code "Q1:A,B"}: Q1 holds A and B and starts with A. {@code ?} after the name
     * makes it optional to start, {@code !} optional to end.
     */
    private static String segment(String prefix, String... paths) {
        StringBuilder sb = new StringBuilder(prefix + "Z a s:ChoiceSegment .\n");
        for (String p : paths) {
            String name = p.substring(0, 2);
            String flags = p.substring(2, p.indexOf(':'));
            String[] states = p.substring(p.indexOf(':') + 1).split(",");
            sb.append("%1$sZ s:contains %1$s%2$s .\n%1$s%2$s a s:ChoiceSegmentPath ; s:hasInitialState %1$s%3$s .\n".formatted(prefix, name, states[0]));
            for (String s : states) sb.append("%1$s%2$s s:contains %1$s%3$s .\n".formatted(prefix, name, s));
            if (flags.contains("?")) sb.append("%s%s s:isOptionalToStartChoiceSegmentPath true .\n".formatted(prefix, name));
            if (flags.contains("!")) sb.append("%s%s s:isOptionalToEndChoiceSegmentPath \"true\" .\n".formatted(prefix, name));
        }
        return sb.toString();
    }

    private static void check(String expected, String x, String xExtra, String y, String yExtra) {
        VerificationReport r = Models.verify(Models.spec(x, xExtra), Models.impl(y, yExtra));
        assertEquals(expected, broken(r), r.toString());
    }

    // ---------------------------------------------------------------- only Y has a segment

    @Test
    void rulesHoldInEveryRun() {
        String parcel = "S>Z F-t1>Z A>B B>Q1 C>Q2 Z>E S>F";
        // "Order triggers invoice": F is before the segment, C in a path of its own.
        check("valid", "F trigger:t1 C", "", parcel, segment("y:", "Q1:A,B", "Q2:C"));
        check("B5", "F trigger:t1 C", "", parcel, segment("y:", "Q1:A,B", "Q2?:C"));
        check("valid", "F trigger:t1 C", "", parcel, segment("y:", "Q1:A,B", "Q2!:C"));
        // B can be left out if its path can be given up in A.
        check("valid", "F trigger:t1 B", "", parcel, segment("y:", "Q1:A,B", "Q2:C"));
        check("B5", "F trigger:t1 B", "", parcel, segment("y:", "Q1!:A,B", "Q2:C"));
        // C may come before A.
        check("B6", "A prec:t2 C", "", "S>Z A-t2>B B>Q1 C>Q2 Z>E", segment("y:", "Q1:A,B", "Q2:C"));
        check("valid", "A std:t2 B", "", "S>Z A-t2>B B>Q1 C>Q2 Z>E", segment("y:", "Q1:A,B", "Q2:C"));
        // The other path may already be done when A is left.
        check("B5", "A trigger:t2 C", "", "S>Z A-t2>B B>Q1 C>Q2 Z>E", segment("y:", "Q1:A,B", "Q2:C"));
    }

    @Test
    void givingUpAPath() {
        check("valid", "A std:t2 B", "", "S>Z A-t2>B B>Q1 C>Q2 Z>E", segment("y:", "Q1?:A,B", "Q2:C"));
        check("B7", "A std:t2 B", "", "S>Z A-t2>B B>Q1 C>Q2 Z>E", segment("y:", "Q1!:A,B", "Q2:C"));
        check("valid", "A prec:t2 B", "", "S>Z A-t2>B B>Q1 C>Q2 Z>E", segment("y:", "Q1!:A,B", "Q2:C"));
    }

    @Test
    void otherRulesWithMixedSteps() {
        // A restrictor between two paths is always broken; in one path the sequence is clear.
        check("B10", "A restrict:t3 C", "", "S>Z A>B B>Q1 C>Q2 Z>E", segment("y:", "Q1:A,B", "Q2:C"));
        check("valid", "B restrict:t3 A", "", "S>Z A>B B>Q1 C>Q2 Z>E", segment("y:", "Q1:A,B", "Q2:C"));
        // A step of another path between A and B is no insertion, and no loop.
        check("valid", "A final:t2 B", "x:A a:cycleAllowed false .\n", "S>Z A-t2>B B>Q1 C>Q2 Z>E", segment("y:", "Q1:A,B", "Q2:C"));
        check("B9", "A final:t2 B", "", "S>Z A-t2>D D>B B>Q1 C>Q2 Z>E", segment("y:", "Q1:A,D,B", "Q2:C"));
        check("B3", "A; B", "x:A a:cycleAllowed false .\n", "S>Z A>B B>A B>Q1 C>Q2 Z>E", segment("y:", "Q1:A,B", "Q2:C"));
        // A and B together lead to C, wherever they are.
        check("valid", "{A,B} std:t2 C", "", "S>Z A-t2>Q1 B-t2>Q2 Z>C C>E", segment("y:", "Q1:A", "Q2:B"));
        // A timeout can leave the segment at any time.
        check("B5", "F trigger:t1 C", "", "S>F F-t1>Z A>B B>Q1 C>Q2 Z>E Z>E", segment("y:", "Q1:A,B", "Q2:C")
                + "y:T6 a s:DayTimeTimerTransition .\n");
    }

    @Test
    void aLoopThroughTheSegment() {
        check("valid", "A std:t2 B; B std:t3 C", "", "S>Z A-t2>B B-t3>Q1 D>Q2 Z>C C>Z C>E", segment("y:", "Q1:A,B", "Q2:D"));
    }

    // ---------------------------------------------------------------- X has a segment

    private static final String X = "A std:t1 B; B std:t2 Q1; C std:t3 Q2; Z std:t4 F";
    private static final String X_SEGMENT = segment("x:", "Q1:A,B", "Q2?:C");
    private static final String LINKS = "y:Z a:implements x:Z . y:Q1 a:implements x:Q1 . y:Q2 a:implements x:Q2 .\n";
    private static final String Y = "S>Z A-t1>B B-t2>Q1 C-t3>Q2 Z-t4>F F>E";

    @Test
    void theSameSegment() {
        check("valid", X, X_SEGMENT, Y, segment("y:", "Q1:A,B", "Q2?:C") + LINKS);
        // Something may be added in a path, as everywhere.
        check("valid", X, X_SEGMENT, "S>Z A-t1>D D>B B-t2>D2 D2>Q1 C-t3>Q2 Z-t4>F F>E", segment("y:", "Q1:A,D,B,D2", "Q2?:C") + LINKS);
        check("B9", X.replace("std:t1", "final:t1"), X_SEGMENT, "S>Z A-t1>D D>B B-t2>Q1 C-t3>Q2 Z-t4>F F>E",
                segment("y:", "Q1:A,D,B", "Q2?:C") + LINKS);
        check("B7", X, X_SEGMENT, "S>Z A-t1>B A>Q1 B-t2>Q1 C-t3>Q2 Z-t4>F F>E", segment("y:", "Q1:A,B", "Q2?:C") + LINKS);
        check("M2", "A; B; C std:t3 Q2; Z std:t4 F", segment("x:", "Q1:A,B", "Q2:C"),
                "S>Z A>Q1 C-t3>Q2 Z-t4>F F>E", segment("y:", "Q1:A", "Q2:C") + LINKS);
        // The rules inside a path that can be given up hold for the path alone.
        check("valid", X, segment("x:", "Q1!:A,B", "Q2:C"), Y, segment("y:", "Q1!:A,B", "Q2:C") + LINKS);
    }

    @Test
    void theSegmentStaysAsItIs() {
        for (String other : new String[] {segment("y:", "Q1:A,B", "Q2:C"), segment("y:", "Q1?:A,B", "Q2?:C"), segment("y:", "Q1!:A,B", "Q2?:C")}) {
            check("H4", X, X_SEGMENT, Y, other + LINKS);
        }
        // An additional path, a missing one, and one that is there twice.
        check("H4", X, X_SEGMENT, Y + " D>Q3", segment("y:", "Q1:A,B", "Q2?:C", "Q3?:D") + LINKS);
        check("H4", "A std:t1 B; B std:t2 Q1; D std:t3 Q2; Z std:t4 F", segment("x:", "Q1:A,B", "Q2?:D"), "S>Z A-t1>B B-t2>Q1 Z-t4>F F>E",
                segment("y:", "Q1:A,B") + LINKS);
        // No segment at all, only a sequence.
        VerificationReport r = Models.verify(Models.spec(X, X_SEGMENT), Models.impl("S>A A-t1>B B-t2>C C-t3>F F>E", ""));
        assertTrue(broken(r).contains("M2") && broken(r).contains("H4"), r.toString());
        // A state in the wrong path.
        r = Models.verify(Models.spec(X, X_SEGMENT), Models.impl("S>Z A-t1>B B-t2>Q1 C2>B D-t3>Q2 Z-t4>F F>E",
                segment("y:", "Q1:A,B,C2", "Q2?:D") + LINKS));
        assertTrue(broken(r).contains("H4"), r.toString());
        // Another kind of state.
        r = Models.verify(Models.spec("Z std:t4 F", segment("x:")), Models.impl("S>D D-t4>F F>E", "y:D a:implements x:Z .\n"));
        assertEquals("B1", broken(r), r.toString());
    }

    // ---------------------------------------------------------------- guards, split subjects, abstract models

    @Test
    void guardsGuardTheWholeSegmentOrNothing() {
        String y = "S>Z A-t1>B B>Q1 C>Q2 Z>E";
        String good = segment("y:", "Q1:A,B", "Q2:C");
        for (String part : new String[] {"A", "A,B", "Q1", "C,Q2"}) {
            check("H7", "A std:t1 B", "", y, good + Models.implGuard("G", "G1>R", part));
        }
        for (String all : new String[] {"", "Z", "A,B,C", "Q1,Q2", "A,B,Q2", "S"}) {
            check("valid", "A std:t1 B", "", y, good + Models.implGuard("G", "G1>R", all));
        }
        // A guard that ends the process after A.
        check("B7", "A std:t1 B", "", y, good + Models.implGuard("G", "G1>GK", "Z"));
        check("B7", "A std:t1 B", "", y, good + Models.implGuard("G", "G1>GK", ""));
        check("valid", "A std:t1 B", "", y, good + Models.implGuard("G", "G1>GK", "S"));
        check("valid", "A prec:t1 B", "", y, good + Models.implGuard("G", "G1>GK", "Z"));
        // It cannot continue inside the segment.
        check("H7", "A std:t1 B", "", y, good + Models.implGuard("G", "G1>JB", "S"));
    }

    @Test
    void guardOfTheSpecification() {
        String guard = Models.specGuard("G", "F std:t8 HK", "Z").replace("x:JA a s:StateReference ; s:references x:A .\n", "");
        String x = Models.spec("A std:t1 B; B std:t2 Q1; D std:t3 Q2; Z std:t4 H", segment("x:", "Q1:A,B", "Q2:D") + guard);
        String y = "S>Z A-t1>B B-t2>Q1 D-t3>Q2 Z-t4>H H>E";
        String own = segment("y:", "Q1:A,B", "Q2:D") + LINKS + "y:D a:implements x:D .\n";
        String link = "y:G a:implements x:G .\n";
        for (String[] c : new String[][] {{"valid", "Z"}, {"valid", "Q1,Q2"}, {"B22", "S"}}) {
            VerificationReport r = Models.verify(x, Models.impl(y, own + Models.implGuard("G", "F1-t8>FK", c[1]) + "y:F1 a:implements x:F . y:FK a:implements x:HK .\n" + link));
            assertTrue(c[0].equals("valid") ? broken(r).equals("valid") : broken(r).contains(c[0]), c[1] + r);
        }
        String half = Models.spec("A std:t1 B; B std:t2 Q1; D std:t3 Q2; Z std:t4 H", segment("x:", "Q1:A,B", "Q2:D")
                + guard.replace("s:guardsState x:Z", "s:guardsState x:A"));
        VerificationReport r = Models.verify(half, Models.impl(y, own));
        assertTrue(r.findings(Severity.SPECIFICATION_ERROR).stream().anyMatch(f -> f.rule().equals("H7")), r.toString());
    }

    /** A timeout of the segment ends it while A was not yet left, or while the other path goes on. */
    @Test
    void anInterruptionWithoutLeavingTheState() {
        String cancel = "y:T5 a s:UserCancelTransition .\n";
        String y = "S>Z A-t1>B B>Q1 C>Q2 Z>E Z>E";
        check("B7", "A std:t1 B", "", y, segment("y:", "Q1:A,B", "Q2:C") + cancel);
        check("valid", "A prec:t1 B", "", y, segment("y:", "Q1:A,B", "Q2:C") + cancel);
    }

    @Test
    void aSegmentIsNotSplitUp() {
        String x = Models.spec(X, X_SEGMENT);
        String second = "y:P2 a s:FullySpecifiedSubject ; a:implements x:P ; s:containsBaseBehavior y:PB2 . y:Y s:contains y:P2 .\n"
                + "y:PB2 a s:SubjectBaseBehavior ; s:hasInitialState y:V ; s:contains y:V , y:W , y:VW .\n"
                + "y:V a s:DoState , s:InitialStateOfBehavior . y:W a s:DoState , s:EndState .\n"
                + "y:VW a s:DoTransition ; s:hasSourceState y:V ; s:hasTargetState y:W .\n";
        // C is in the other part.
        VerificationReport r = Models.verify(x, Models.impl("S>Z A-t1>B B-t2>Q1 D-t3>Q2 Z-t4>F F>E", segment("y:", "Q1:A,B", "Q2?:D") + LINKS
                + second + "y:V a:implements x:C .\n"));
        assertTrue(broken(r).contains("H4"), r.toString());
        // No part has the segment.
        r = Models.verify(x, Models.impl("S>A A-t1>B B-t2>F F>E", second + "y:V a:implements x:C .\n"));
        assertTrue(broken(r).contains("H8"), r.toString());
        // One part has all of it, the other one what follows. That much is right, but the rest cannot be checked.
        r = Models.verify(x, Models.impl("S>Z A-t1>B B-t2>Q1 C-t3>Q2 Z>E", segment("y:", "Q1:A,B", "Q2?:C") + LINKS
                + second + "y:V a:implements x:F .\n"));
        assertEquals("not fully checked", broken(r), r.toString());
    }

    @Test
    void anAbstractModelWithASegment() {
        String y = Models.spec("A trigger:t1 B; B std:t2 Q1; C std:t3 Q2; Z std:t4 F", segment("x:", "Q1:A,B", "Q2?:C")).replace("x:", "y:")
                + LINKS + "y:P a:implements x:P .\n";
        for (String s : new String[] {"A", "B", "C", "F", "t1", "t2", "t3", "t4"}) y += "y:%s a:implements x:%s .\n".formatted(s, s);
        String x = Models.spec(X, X_SEGMENT);
        assertEquals("valid", broken(Models.verify(x, y)));
        String other = y.replace("y:Q2 s:isOptionalToStartChoiceSegmentPath true .", "");
        assertEquals("H4", broken(Models.verify(x, other)));
        // Neither has to say what comes after the segment.
        String shortX = Models.spec("A std:t1 B; B std:t2 Q1; C std:t3 Q2; Z", X_SEGMENT);
        String shortY = Models.spec("A std:t1 B; B std:t2 Q1; C std:t3 Q2; Z", segment("x:", "Q1:A,B", "Q2?:C")).replace("x:", "y:") + LINKS + "y:P a:implements x:P .\n";
        for (String s : new String[] {"A", "B", "C", "t1", "t2", "t3"}) shortY += "y:%s a:implements x:%s .\n".formatted(s, s);
        assertEquals("valid", broken(Models.verify(shortX, shortY)));
        // What must come after A can still come after the segment, but A need not be given up on the way.
        String only = Models.spec("A std:t1 D; D std:t2 Q1; C std:t3 Q2; B; Z", segment("x:", "Q1:A,D", "Q2:C")).replace("x:", "y:")
                + "y:P a:implements x:P . y:A a:implements x:A . y:B a:implements x:B . y:t1 a:implements x:t1 .\n";
        assertEquals("valid", broken(Models.verify(Models.spec("A trigger:t1 B", ""), only)));
        String ends = only.replace("y:Z a s:ChoiceSegment", "y:Z a s:ChoiceSegment , s:EndState");
        assertEquals("B5", broken(Models.verify(Models.spec("A trigger:t1 B", ""), ends)));
    }

    // ---------------------------------------------------------------- mistakes in a model, and limits

    @Test
    void mistakesOfTheModel() {
        String good = segment("y:", "Q1:A,B", "Q2:C");
        check("valid", "A", "", "S>Z A>B B>Q1 C>Q2 Z>E", good);
        check("H6", "A", "", "S>Z A>B B>Q1 C>Q2 Z>E B>E", good);
        check("H6", "A", "", "S>Z A>B B>Q1 C>Q2 Z>E B>C", good);
        check("H6", "A", "", "S>Z A>B B>Q1 C>Q2 Z>E S>B", good);
        check("H6", "A", "", "S>Z A>B B>Q1 C>Q2", good);
        check("H6", "A", "", "S>Z A>B B>Q1 C>Q2 Z>E", good + "y:B a s:EndState .\n");
        check("H6", "A", "", "S>Z A>B B>Q1 C>Q2 Z>E", good.replace("y:Q1 a s:ChoiceSegmentPath ; s:hasInitialState y:A", "y:Q1 a s:ChoiceSegmentPath"));
        VerificationReport r = Models.verify(Models.spec("A std:t1 B; B std:t2 Q1; A std:t9 F; Z std:t4 F", segment("x:", "Q1:A,B")), Models.impl(Y, good));
        assertEquals("H6", r.findings(Severity.SPECIFICATION_ERROR).getFirst().rule(), r.toString());
        // The segment itself is missing in the behavior.
        check("H6", "A", "", "S>A A>B B>Q1 C>Q2", good);
        // The first state given only by a transition, and a last state without an exit.
        check("valid", "A std:t1 B", "", "S>Z Q1>A A-t1>B C>Q2 Z>E", good.replace("y:Q1 a s:ChoiceSegmentPath ; s:hasInitialState y:A", "y:Q1 a s:ChoiceSegmentPath"));
    }

    @Test
    void whatIsNotSupported() {
        String good = segment("y:", "Q1:A,B", "Q2:C");
        check("not fully checked", "A", "", "S>Z A>B B>Q1 C>Q2 Z>E", good + "y:Q1 s:contains y:Z2 . y:Z2 a s:ChoiceSegment .\n");
        check("valid", "A", "", "S>Z A>B B>Q1 C>Q2 Z>E", good + Models.implGuard("G", "G1>R", ""));
        // Too many situations: nine paths with three states each.
        StringBuilder t = new StringBuilder("S>Z Z>E");
        String[] paths = new String[9];
        for (int p = 0; p < 9; p++) {
            paths[p] = "P%d:D%d1,D%d2,D%d3".formatted(p, p, p, p);
            t.append(" D%d1>D%d2 D%d2>D%d3 D%d3>P%d".formatted(p, p, p, p, p, p));
        }
        check("not fully checked", "A", "", t.toString().replace("D01", "A").replace("D02", "D2"),
                segment("y:", paths).replace("D01", "A").replace("D02", "D2"));
    }

    // ---------------------------------------------------------------- compared with all runs, listed one by one

    private record Path(List<String> states, boolean start, boolean end) { }

    /** All runs through the paths, by the definition of H1 and H2. */
    private static void runs(List<Path> paths, int[] at, List<String> run, List<List<String>> result) {
        boolean done = true;
        for (int p = 0; p < at.length; p++) {
            Path path = paths.get(p);
            done &= at[p] == 0 ? path.start() : path.end() || at[p] > path.states().size();
            if (at[p] > path.states().size()) continue;
            at[p]++;
            // The last step only finishes the path.
            boolean enters = at[p] <= path.states().size();
            if (enters) run.add(path.states().get(at[p] - 1));
            else run.add("leave " + path.states().getLast());
            runs(paths, at, run, result);
            run.removeLast();
            at[p]--;
        }
        if (done) result.add(List.copyOf(run));
    }

    @Test
    void sameAsAllRuns() {
        Random random = new Random(7);
        int good = 0;
        int bad = 0;
        for (int n = 0; n < 600; n++) {
            List<String> states = new ArrayList<>(List.of("A", "B", "D1", "D2"));
            Collections.shuffle(states, random);
            boolean before = random.nextInt(3) == 0; // the first one is before the segment
            boolean after = random.nextInt(3) == 0;  // the last one is after it
            List<String> inside = states.subList(before ? 1 : 0, after ? 3 : 4);
            int cut = 1 + random.nextInt(inside.size() - 1);
            List<Path> paths = List.of(new Path(inside.subList(0, cut), random.nextInt(3) == 0, random.nextInt(3) == 0),
                    new Path(inside.subList(cut, inside.size()), random.nextInt(3) == 0, random.nextInt(3) == 0));
            StringBuilder t = new StringBuilder(before ? "S>" + states.getFirst() + " " + label(states.getFirst()) + ">Z" : "S>Z");
            String[] texts = new String[2];
            for (int p = 0; p < 2; p++) {
                List<String> own = paths.get(p).states();
                texts[p] = "Q" + (p + 1) + (paths.get(p).start() ? "?" : "") + (paths.get(p).end() ? "!" : "") + ":" + String.join(",", own);
                for (int i = 0; i < own.size(); i++) t.append(' ').append(label(own.get(i))).append('>').append(i + 1 < own.size() ? own.get(i + 1) : "Q" + (p + 1));
            }
            t.append(after ? " Z>" + states.getLast() + " " + label(states.getLast()) + ">E" : " Z>E");
            List<List<String>> inner = new ArrayList<>();
            runs(paths, new int[2], new ArrayList<>(), inner);
            boolean trigger = random.nextBoolean();
            boolean valid = inner.stream().allMatch(r -> {
                List<String> run = new ArrayList<>(r);
                if (before) run.addFirst(states.getFirst());
                if (after) run.addLast(states.getLast());
                return trigger ? isTriggered(run, paths) : !run.contains("B") || run.contains("A") && run.indexOf("A") < run.indexOf("B");
            });
            VerificationReport r = Models.verify(Models.spec("A " + (trigger ? "trigger" : "prec") + ":t1 B", ""),
                    Models.impl(t.toString(), segment("y:", texts)));
            // B16: the exit must at least be able to lead to B.
            boolean says = r.findings(Severity.ERROR).stream().allMatch(f -> !trigger && f.rule().equals("B16"));
            assertEquals(valid, says, (trigger ? "trigger " : "prec ") + t + " " + String.join(" ", texts) + "\n" + r);
            if (valid) good++;
            else bad++;
        }
        assertTrue(good > 60 && bad > 60, good + " " + bad);
    }

    private static String label(String state) {
        return state.equals("A") ? "A-t1" : state;
    }

    /** B after A was left; if its path was given up in A, after A was entered. */
    private static boolean isTriggered(List<String> run, List<Path> paths) {
        int a = run.indexOf("A");
        if (a < 0) return true;
        int left = run.indexOf("leave A");
        for (Path p : paths) {
            int i = p.states().indexOf("A");
            if (i >= 0 && i + 1 < p.states().size()) left = run.indexOf(p.states().get(i + 1));
        }
        return run.indexOf("B") >= (left < 0 ? a : left) && run.contains("B");
    }
}
