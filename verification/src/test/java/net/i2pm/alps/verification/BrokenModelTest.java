package net.i2pm.alps.verification;

import org.junit.jupiter.api.Test;

import static net.i2pm.alps.verification.BehaviorRulesTest.broken;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Mistakes in the drawing of a model are reported, in both models; they never end the check with an exception. */
class BrokenModelTest {

    private static final String X = Models.spec("A std:t1 B", "");
    private static final String Y = Models.impl("S>A A-t1>B B>E", "");

    private static void check(String expected, String x, String y) {
        VerificationReport report = Models.verify(x, y);
        assertTrue(report.toString().contains(expected), report.toString());
        assertEquals("not fully checked", broken(report), report.toString());
    }

    @Test
    void aTransitionLeavesItsBehavior() {
        for (String kind : new String[] {"std", "trigger", "prec", "final", "advice", "restrict"}) {
            String x = Models.spec("A " + kind + ":t1 B", "");
            check("Specification: The transition \"t1\" leaves its behavior.", x.replace("s:contains x:A , x:B ,", "s:contains x:A ,"), Y);
            check("Specification: The transition \"t1\" leaves its behavior.", x.replace("s:contains x:A , x:B ,", "s:contains x:B ,"), Y);
        }
        check("Implementing model: The transition \"T1\" leaves its behavior.", X, Y.replace("s:contains y:A , y:B ,", "s:contains y:A ,"));
        check("Implementing model: The transition \"T1\" leaves its behavior.", X, Y.replace("s:contains y:A , y:B ,", "s:contains y:B ,")
                .replace("y:T0 s:hasSourceState y:S ; s:hasTargetState y:A", "y:T0 s:hasSourceState y:S ; s:hasTargetState y:B"));
    }

    @Test
    void aTransitionHasNoOrigin() {
        check("Specification: The transition \"t1\" has no origin or no target.", X.replace("s:hasSourceState x:A ;", ""), Y);
        check("Implementing model: The transition \"T1\" has no origin or no target.", X, Y.replace("y:T1 s:hasSourceState y:A ;", "y:T1"));
    }

    @Test
    void aTransitionHasTwoOrigins() {
        check("Specification: The transition \"t1\" has more than one origin.", X + "x:t1 s:hasSourceState x:B .\n", Y);
        check("Implementing model: The transition \"T1\" has more than one origin.", X, Y + "y:T1 s:hasSourceState y:S .\n");
    }

    @Test
    void aGroupContainsItself() {
        String x = Models.spec("A std:t1 {B,C}", "");
        check("Specification: The group \"G_BC\" contains itself.", x + "x:G_BC s:contains x:G_BC .\n", Y);
        check("Specification: The group \"G_BC\" contains itself.", x + "x:G_BC s:contains x:H . x:H a a:GroupState ; s:contains x:G_BC . x:PB s:contains x:H .\n", Y);
    }

    @Test
    void aFinalTransitionLeadsToAnEmptyGroup() {
        String y = Models.impl("S>A A-t1>D A>B B>E D>E", "y:D a a:GroupState .\n");
        VerificationReport r = Models.verify(Models.spec("A final:t1 B", ""), y);
        assertTrue(broken(r).contains("B9"), r.toString());
    }

    @Test
    void aStateLiesInTwoPaths() {
        String segment = """
                y:D0 a s:ChoiceSegment ; s:contains y:P1 , y:P2 . y:P1 a s:ChoiceSegmentPath ; s:contains y:A , y:B ; s:hasInitialState y:A .
                y:P2 a s:ChoiceSegmentPath ; s:contains y:B ; s:hasInitialState y:B .
                """;
        VerificationReport r = Models.verify(X, Models.impl("S>D0 D0>E A-t1>B B>P2", segment));
        assertEquals("H6", broken(r), r.toString());
        assertTrue(r.toString().contains("\"B\" lies in the paths \"P1\" and \"P2\"."), r.toString());
    }

    /** No mistake: a final transition that does not lead to its target, inside a choice segment that only Y has. */
    @Test
    void aFinalTransitionInsideAChoiceSegment() {
        String segment = """
                y:D0 a s:ChoiceSegment ; s:contains y:P1 , y:P2 . y:P1 a s:ChoiceSegmentPath ; s:contains y:A , y:D ; s:hasInitialState y:A .
                y:P2 a s:ChoiceSegmentPath ; s:contains y:B ; s:hasInitialState y:B .
                """;
        for (String path : new String[] {"A-t1>D D>P1", "A-t1>P1 D>P1"}) {
            VerificationReport r = Models.verify(Models.spec("A final:t1 B", ""), Models.impl("S>D0 D0>E B>P2 " + path, segment));
            assertTrue(broken(r).contains("B9"), r.toString());
        }
    }
}
