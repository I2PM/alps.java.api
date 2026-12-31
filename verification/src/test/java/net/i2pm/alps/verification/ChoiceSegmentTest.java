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

    // ---------------------------------------------------------------- jumps of guards into a segment, interruptions

    /** Rule B25 in a segment: a state in a path is interrupted together with the whole segment. */
    @Test
    void additionalGuardsAreForbidden() {
        String x = "A std:t1 B; B std:t2 Q1; D std:t3 Q2; Z std:t4 H";
        String xs = segment("x:", "Q1:A,B", "Q2:D");
        String y = "S>Z A-t1>B B-t2>Q1 D-t3>Q2 Z-t4>H H>E";
        String ys = segment("y:", "Q1:A,B", "Q2:D") + LINKS + "y:D a:implements x:D .\n";
        check("valid", x, xs, y, ys + Models.implGuard("G", "G1>R", ""));
        for (String place : new String[] {"A", "Q1", "Z", "PB", "P"}) {
            String no = xs + "x:" + place + " a:additionalGuardsAllowed false .\n";
            check("B25", x, no, y, ys + Models.implGuard("G", "G1>R", ""));
            check("B25", x, no, y, ys + Models.implGuard("G", "G1>R", "Z").replace("s:guardsState y:Z", "s:guardsState y:Z , y:A , y:B , y:D , y:Q1 , y:Q2"));
            check("valid", x, no, y, ys);
            if (!place.startsWith("P")) check("valid", x, no, y, ys + Models.implGuard("G", "G1>R", "H"));
        }
    }

    @Test
    void aGuardJumpsIntoTheSegment() {
        String y = "S>Z A-t1>B B>Q1 C>Q2 Z>E";
        String good = segment("y:", "Q1:A,B", "Q2:C");
        // From before the segment straight to B or C: A was not there yet.
        check("B6", "A prec:t1 B", "", y, good + Models.implGuard("G", "G1>JB", "S"));
        check("valid", "A prec:t1 B", "", y, good + Models.implGuard("G", "G1>JC", "S"));
        // From inside, the other path stays where it is; Q1 goes on at B.
        check("valid", "A trigger:t1 B", "", y, good + Models.implGuard("G", "G1>JB", "Z"));
        check("valid", "A trigger:t1 B", "", y, good + Models.implGuard("G", "G1>JC", "Z"));
        check("B5", "C trigger:t9 B", "", "S>Z A>B B>Q1 C-t9>Q2 Z>E", good + Models.implGuard("G", "G1>JB", "Z"));
        // After the segment back to A: everything can come again, but C need not.
        check("valid", "A std:t1 B", "", "S>Z A-t1>B B>Q1 C>Q2 Z>F F>E", good + Models.implGuard("G", "G1>JA", "F"));
    }

    /** Rule H10: only X decides whether its segment can be left before the paths are finished. */
    @Test
    void aSegmentOfTheSpecificationIsFinished() {
        String own = segment("y:", "Q1:A,B", "Q2?:C") + LINKS;
        String timeout = "y:T%d a s:DayTimeTimerTransition .\n";
        check("valid", X, X_SEGMENT, Y + " Z-t9>G G>Z", own + timeout.formatted(6));
        check("H10", X, X_SEGMENT, Y + " Z>F", own + timeout.formatted(6));
        check("H10", X, X_SEGMENT, Y + " Z>G G>F", own + timeout.formatted(6));
        String xTimeout = X + "; Z std:t5 F";
        String t5 = "x:t5 a s:DayTimeTimerTransition .\n";
        String spec = Models.spec(xTimeout, X_SEGMENT + t5).replaceAll("x:t5 a (s|a):(?!DayTime)\\w+", "x:t5 a s:DayTimeTimerTransition");
        VerificationReport r = Models.verify(spec, Models.impl(Y + " Z-t5>F", own + timeout.formatted(6)));
        assertEquals("valid", broken(r), r.toString());
        // Guards: to the end, behind the segment, back into it, or before it.
        assertTrue(broken(verify(own + Models.implGuard("G", "G1>GK", "Z"))).contains("H10"));
        assertTrue(broken(verify(own + Models.implGuard("G", "G1>JF", "Z"))).contains("H10"));
        assertEquals("valid", broken(verify(own + Models.implGuard("G", "G1>JZ", "Z"))));
        assertEquals("valid", broken(verify(own + Models.implGuard("G", "G1>JS", "Z"))));
        assertEquals("valid", broken(verify(own + Models.implGuard("G", "G1>JA", "Z"))));
        // From S straight to B, without A.
        assertTrue(broken(verify(own + Models.implGuard("G", "G1>JB", "S"))).contains("B7"), verify(own + Models.implGuard("G", "G1>JB", "S")).toString());
        // Entered again, a path that need not start leaves C without its successor.
        String x = "A std:t1 Q1; C std:t2 D; D std:t3 Q2; Z std:t4 F";
        String y = "S>Z A-t1>Q1 C-t2>D D-t3>Q2 Z-t4>F F>E Z>S";
        String[] paths = {"Q1:A", "Q2:C,D"};
        String link = LINKS + "y:D a:implements x:D .\n";
        check("valid", x, segment("x:", paths), y, segment("y:", paths) + link + timeout.formatted(6));
        paths[1] = "Q2?:C,D";
        check("B7", x, segment("x:", paths), y, segment("y:", paths) + link + timeout.formatted(6));
        check("valid", x, segment("x:", paths), y.replace(" Z>S", ""), segment("y:", paths) + link);
    }

    private static VerificationReport verify(String yExtra) {
        return Models.verify(Models.spec(X, X_SEGMENT), Models.impl(Y, yExtra));
    }

    // ---------------------------------------------------------------- segments inside each other

    /** Another segment N with the paths N1 and N2, as a state of the path Q1. */
    private static String inner(String prefix, String... paths) {
        return segment(prefix, paths).replace(prefix + "Z ", prefix + "N ");
    }

    @Test
    void segmentsInsideEachOther() {
        String y = "S>Z A-t1>N N>Q1 B>N1 C>N2 D>Q2 Z>E";
        String good = segment("y:", "Q1:A,N", "Q2:D") + inner("y:", "N1:B", "N2:C") + "y:D a:implements x:D .\n";
        check("valid", "A trigger:t1 B", "", y, good);
        check("B5", "A trigger:t1 D", "", y, good);
        check("valid", "A prec:t1 C", "", y, good);
        check("B6", "B prec:t9 C", "", y.replace("B>N1", "B-t9>N1"), good);
        check("B5", "A trigger:t1 B", "", y, segment("y:", "Q1:A,N", "Q2:D") + inner("y:", "N1?:B", "N2:C"));
        // Giving up the outer path gives up everything in it.
        check("B5", "A trigger:t1 B", "", y, segment("y:", "Q1!:A,N", "Q2:D") + inner("y:", "N1:B", "N2:C"));
        // A timeout of the inner segment ends only this one.
        check("B5", "A trigger:t1 B", "", y + " N>Q1", good + "y:T7 a s:DayTimeTimerTransition .\n");
        check("valid", "S trigger:t9 D", "", y.replace("S>Z", "S-t9>Z") + " N>Q1", good + "y:S a:implements x:S . y:T7 a s:DayTimeTimerTransition .\n");
        // A tool may list the inner states in the outer path too.
        check("valid", "A trigger:t1 B", "", y, good + "y:Q1 s:contains y:B , y:C , y:N1 .\n");
        // Guards guard all levels together.
        for (String all : new String[] {"Z", "Q1,Q2", "A,B,C,D", "A,N,D"}) check("valid", "A trigger:t1 B", "", y, good + Models.implGuard("G", "G1>R", all));
        for (String part : new String[] {"N", "B", "A,B,C", "Q1"}) check("H7", "A trigger:t1 B", "", y, good + Models.implGuard("G", "G1>R", part));
        check("valid", "A trigger:t1 B", "", y, good + Models.implGuard("G", "G1>JB", "Z"));
        check("B6", "A prec:t1 B", "", y, good + Models.implGuard("G", "G1>JB", "S"));
    }

    @Test
    void segmentsInsideEachOtherInTheSpecification() {
        String x = "A std:t1 N; N std:t2 Q1; B std:t3 N1; C std:t5 N2; D std:t6 Q2; Z std:t4 F";
        String y = "S>Z A-t1>N N-t2>Q1 B-t3>N1 C-t5>N2 D-t6>Q2 Z-t4>F F>E";
        String links = LINKS + "y:N a:implements x:N . y:N1 a:implements x:N1 . y:N2 a:implements x:N2 . y:D a:implements x:D .\n";
        String xs = segment("x:", "Q1:A,N", "Q2:D") + inner("x:", "N1:B", "N2?:C");
        String ys = segment("y:", "Q1:A,N", "Q2:D") + inner("y:", "N1:B", "N2?:C") + links;
        check("valid", x, xs, y, ys);
        check("H4", x, xs, y, segment("y:", "Q1:A,N", "Q2:D") + inner("y:", "N1:B", "N2:C") + links);
        check("H10", x, xs, y + " N>Q1", ys + "y:T8 a s:DayTimeTimerTransition .\n");
        // More in an inner path, a whole segment in it, and an inner path that skips a state.
        check("valid", x, xs, y.replace("B-t3>N1", "B-t3>G G>N1"), segment("y:", "Q1:A,N", "Q2:D") + inner("y:", "N1:B,G", "N2?:C") + links);
        String deep = inner("y:", "M1:G1", "M2:G2").replace("y:N ", "y:M ");
        check("valid", x, xs, y.replace("B-t3>N1", "B-t3>M M>N1 G1>M1 G2>M2"), segment("y:", "Q1:A,N", "Q2:D") + inner("y:", "N1:B,M", "N2?:C") + deep + links);
        String two = x.replace("B std:t3 N1", "B std:t3 H; H std:t7 N1");
        String xTwo = segment("x:", "Q1:A,N", "Q2:D") + inner("x:", "N1:B,H", "N2?:C");
        String yTwo = segment("y:", "Q1:A,N", "Q2:D") + inner("y:", "N1:B,H", "N2?:C") + links + "y:H a:implements x:H .\n";
        check("valid", two, xTwo, y.replace("B-t3>N1", "B-t3>H H-t7>N1"), yTwo);
        check("B7", two, xTwo, y.replace("B-t3>N1", "B-t3>H H-t7>N1 B>N1"), yTwo);
        // Drawn flat in Y, without the inner segment.
        VerificationReport r = Models.verify(Models.spec(x, xs), Models.impl("S>Z A-t1>B B-t2>C C-t2>Q1 D-t6>Q2 Z-t4>F F>E", segment("y:", "Q1:A,B,C", "Q2:D")
                + LINKS + "y:D a:implements x:D .\n"));
        assertTrue(broken(r).contains("H4") && broken(r).contains("M2"), r.toString());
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
        check("H6", "A", "", "S>Z A>B B>Q1 C>Q2 Z>E", good + "y:Q1 s:contains y:Z .\n");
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
    @RandomModels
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

    /** One moment in a run: which state was left and which one entered; either can be missing. */
    private record Moment(String left, String entered) { }

    /** All runs of a path given by its states; the state N stands for the inner paths. */
    private static List<List<Moment>> runsOf(Path path, List<Path> inner) {
        List<List<Moment>> whole = new ArrayList<>(List.of(List.of()));
        java.util.Set<List<Moment>> result = new java.util.LinkedHashSet<>();
        String last = null;
        for (String s : path.states()) {
            List<List<Moment>> next = new ArrayList<>();
            for (List<Moment> run : whole) {
                List<Moment> longer = new ArrayList<>(run);
                longer.add(new Moment(last, s));
                if (path.end()) result.add(longer);
                if (!s.equals("N")) next.add(longer);
                else for (List<Moment> r : mixed(inner, null)) {
                    List<Moment> all = new ArrayList<>(longer);
                    all.addAll(r);
                    next.add(all);
                }
                // The path can also be given up in the middle of the inner paths.
                if (s.equals("N") && path.end()) for (List<Moment> r : mixed(inner.stream().map(p -> new Path(p.states(), true, true)).toList(), null)) {
                    List<Moment> all = new ArrayList<>(longer);
                    all.addAll(r);
                    result.add(all);
                }
            }
            whole = next;
            last = s;
        }
        for (List<Moment> run : whole) {
            List<Moment> all = new ArrayList<>(run);
            all.add(new Moment(last, null));
            result.add(all);
        }
        if (path.start()) result.add(List.of());
        return List.copyOf(result);
    }

    /** All ways to mix one run of each path. */
    private static List<List<Moment>> mixed(List<Path> paths, List<Path> inner) {
        List<List<Moment>> result = List.of(List.of());
        for (Path p : paths) {
            List<List<Moment>> next = new ArrayList<>();
            for (List<Moment> a : result) for (List<Moment> b : runsOf(p, inner)) mix(a, b, List.of(), next);
            result = next.stream().distinct().toList();
        }
        return result;
    }

    private static void mix(List<Moment> a, List<Moment> b, List<Moment> run, List<List<Moment>> result) {
        if (a.isEmpty() && b.isEmpty()) result.add(run);
        for (int i = 0; i < 2; i++) {
            List<Moment> from = i == 0 ? a : b;
            if (from.isEmpty()) continue;
            List<Moment> longer = new ArrayList<>(run);
            longer.add(from.getFirst());
            List<Moment> rest = from.subList(1, from.size());
            mix(i == 0 ? rest : a, i == 0 ? b : rest, longer, result);
        }
    }

    private static boolean keeps(List<Moment> run, boolean trigger) {
        int a = -1;
        int left = -1;
        int b = -1;
        for (int i = 0; i < run.size(); i++) {
            if ("A".equals(run.get(i).entered())) a = i;
            if ("A".equals(run.get(i).left())) left = i;
            if ("B".equals(run.get(i).entered())) b = i;
        }
        if (!trigger) return b < 0 || a >= 0 && a < b;
        return a < 0 || b >= (left < 0 ? a + 1 : left);
    }

    @Test
    @RandomModels
    void nestedSegmentsAreTheSameAsAllRuns() {
        Random random = new Random(11);
        int good = 0;
        int bad = 0;
        for (int n = 0; n < 800; n++) {
            List<String> states = new ArrayList<>(List.of("A", "B", "D1", "D2"));
            Collections.shuffle(states, random);
            // N1 and N2 have one state each; the others are in Q1 with N, or in Q2.
            List<Path> inner = List.of(new Path(states.subList(0, 1), random.nextInt(4) == 0, random.nextInt(4) == 0),
                    new Path(states.subList(1, 2), random.nextInt(4) == 0, random.nextInt(4) == 0));
            List<String> first = new ArrayList<>(List.of(states.get(2)));
            first.add(random.nextInt(2), "N");
            List<Path> outer = List.of(new Path(first, random.nextInt(4) == 0, random.nextInt(4) == 0),
                    new Path(states.subList(3, 4), random.nextInt(4) == 0, random.nextInt(4) == 0));
            StringBuilder t = new StringBuilder("S>Z Z>E");
            String[] texts = new String[4];
            for (int i = 0; i < 4; i++) {
                Path p = i < 2 ? outer.get(i) : inner.get(i - 2);
                String name = i < 2 ? "Q" + (i + 1) : "N" + (i - 1);
                texts[i] = name + (p.start() ? "?" : "") + (p.end() ? "!" : "") + ":" + String.join(",", p.states());
                for (int k = 0; k < p.states().size(); k++) {
                    t.append(' ').append(label(p.states().get(k))).append('>').append(k + 1 < p.states().size() ? p.states().get(k + 1) : name);
                }
            }
            boolean trigger = random.nextBoolean();
            boolean valid = mixed(outer, inner).stream().allMatch(run -> keeps(run, trigger));
            VerificationReport r = Models.verify(Models.spec("A " + (trigger ? "trigger" : "prec") + ":t1 B", ""),
                    Models.impl(t.toString(), segment("y:", texts[0], texts[1]) + inner("y:", texts[2], texts[3])));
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
