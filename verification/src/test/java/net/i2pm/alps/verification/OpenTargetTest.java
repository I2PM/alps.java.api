package net.i2pm.alps.verification;

import org.junit.jupiter.api.Test;

import static net.i2pm.alps.verification.BehaviorRulesTest.broken;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Rule B28: where a transition of a specification leads is open if it has no target. */
class OpenTargetTest {

    /** The target Z is only a name for "no target" here. */
    private static String open(String rules, String extra) {
        String x = Models.spec(rules, extra).replace(" ; s:hasTargetState x:Z", "").replace("x:Z a a:GeneralAbstractState .\n", "");
        return x.replace(" , x:Z ", " ").replace(" , x:Z .", " .");
    }

    private static VerificationReport check(String expected, String rules, String extra, String behavior) {
        String x = open(rules, extra);
        assertTrue(!x.replace("# Rules: " + rules, "").contains("x:Z"), x);
        VerificationReport report = Models.verify(x, Models.impl(behavior, ""));
        assertEquals(expected, broken(report), report.toString());
        // The same as with a placeholder.
        assertEquals(expected, broken(Models.verify(Models.spec(rules, extra + "x:Z a a:StatePlaceHolder .\n"), Models.impl(behavior, ""))));
        return report;
    }

    @Test
    void theExitMustExistAndLeadsAnywhere() {
        for (String kind : new String[] {"std", "trigger", "prec", "final"}) {
            String rule = "A " + kind + ":t1 Z";
            check("valid", rule, "", "S>A A-t1>E");
            check("valid", rule, "", "S>A A-t1>D D>E");
            check("valid", rule, "", "S>A A-t1>A A>E");
            VerificationReport r = check("B4", rule, "", "S>A A>E");
            assertTrue(r.toString().contains("(\"A\" to \"anywhere\")"), r.toString());
        }
        check("valid", "A advice:t1 Z", "", "S>A A>E");
    }

    @Test
    void otherRulesStayInForce() {
        check("valid", "A std:t1 Z; B std:t2 C", "", "S>A A-t1>B B-t2>C C>E");
        check("B7", "A std:t1 Z; B std:t2 C", "", "S>A A-t1>B B-t2>E C>E");
        // As with a placeholder, an additional exit of A is fine then.
        check("valid", "A std:t1 Z; A std:t2 B", "", "S>A A-t1>E A-t2>B A>D D>E B>E");
        check("B10", "A std:t1 Z; A restrict:r B", "", "S>A A-t1>B B>E");
    }

    private static void placeholder(String expected, String rules, String behavior) {
        VerificationReport report = Models.verify(Models.spec(rules, "x:Z a a:StatePlaceHolder .\n"), Models.impl(behavior, ""));
        assertEquals(expected, broken(report), rules + " | " + behavior + "\n" + report);
    }

    /** Any state can stand for a placeholder, without a link. The rules for the placeholder hold for that state. */
    @Test
    void theStateReachedIsThePlaceholder() {
        String back = "A std:t1 Z; Z restrict:r A";
        placeholder("valid", back, "S>A A-t1>D D>E");
        placeholder("B10", back, "S>A A-t1>D D>A D>E");
        placeholder("B10", back, "S>A A-t1>D D>D2 D2>A D2>E");
        placeholder("B10", "A std:t1 Z; B restrict:r Z", "S>A A-t1>D D>B B>A B>E");
        String on = "A std:t1 Z; Z std:t2 B";
        placeholder("valid", on, "S>A A-t1>D D-t2>B B>E");
        placeholder("valid", on, "S>A A-t1>D D>D2 D2-t2>B B>E");
        placeholder("valid", on, "S>A A-t1,t2>B B>E");
        placeholder("B4", on, "S>A A-t1>D D>B B>E");
        placeholder("B4 B7", on, "S>A A-t1>D D>E B>E");
        placeholder("B7", on, "S>A A-t1>D D-t2>B D>E B>E");
        placeholder("B7", on, "S>A A-t1>D D-t2>B A>E B>E");
        placeholder("valid", "A std:t1 Z; Z prec:t2 B", "S>A A-t1>D D-t2>B D>E B>E");
        String two = "A std:t1 Z; C std:t3 Z; Z std:t2 B";
        placeholder("valid", two, "S>A S>C A-t1>D C-t3>D2 D-t2>B D2-t2>B B>E");
        placeholder("B4", two, "S>A S>C A-t1>D C-t3>D2 D-t2>B D2>B B>E");
        placeholder("valid", "Z std:t1 B", "S-t1>B B>E");
        placeholder("valid", "Z std:t1 B", "S>B B>E");
    }

    /** The same if all of it happens in a path of a choice segment that only Y has. */
    @Test
    void thePlaceholderIsInsideAChoiceSegmentOfTheImplementation() {
        String[][] cases = {{"valid", "A-t1>D D-t2>B B>P1"}, {"B7", "A-t1>D D-t2>B D>P1 B>P1"}, {"B4", "A-t1>D D>B B>P1"}};
        for (String[] c : cases) {
            String segment = """
                    y:C a s:ChoiceSegment ; s:contains y:P1 , y:P2 . y:P1 a s:ChoiceSegmentPath ; s:contains y:A , y:D , y:B ; s:hasInitialState y:A .
                    y:P2 a s:ChoiceSegmentPath ; s:contains y:D9 ; s:hasInitialState y:D9 .
                    """.replace("y:C ", "y:D0 ");
            VerificationReport r = Models.verify(Models.spec("A std:t1 Z; Z std:t2 B", "x:Z a a:StatePlaceHolder .\n"),
                    Models.impl("S>D0 D0>E D9>P2 " + c[1], segment));
            assertEquals(c[0], broken(r), c[1] + "\n" + r);
        }
    }

    @Test
    void whatNeedsATargetIsNotChecked() {
        String restrictor = open("A std:t1 B; A restrict:r Z", "");
        assertEquals("not fully checked", broken(Models.verify(restrictor, Models.impl("S>A A-t1>B B>E", ""))));
        // The target is named, but it is not there.
        String missing = open("A std:t1 Z", "x:t1 s:hasTargetState x:Gone .\n");
        assertEquals("not fully checked", broken(Models.verify(missing, Models.impl("S>A A-t1>E", ""))));
        // An implementation has to say where it goes on.
        String y = Models.impl("S>A A-t1>B B>E", "").replace("y:T1 s:hasSourceState y:A ; s:hasTargetState y:B .", "y:T1 s:hasSourceState y:A .");
        assertEquals("not fully checked", broken(Models.verify(Models.spec("A std:t1 B", ""), y)));
        // An abstract one can leave it open too.
        VerificationReport r = Models.verify(Models.spec("A std:t1 B", ""), y.replace("y:P a s:FullySpecifiedSubject", "y:P a a:AbstractSubject"));
        assertEquals("valid", broken(r), r.toString());
    }

    @Test
    void insideAChoiceSegment() {
        String segment = """
                x:C a s:ChoiceSegment ; s:contains x:P1 , x:P2 . x:PB s:contains x:C .
                x:P1 a s:ChoiceSegmentPath ; s:contains x:A ; s:hasInitialState x:A .
                x:P2 a s:ChoiceSegmentPath ; s:contains x:B ; s:hasInitialState x:B .
                x:B a a:GeneralAbstractState . x:t2 a s:DoTransition ; s:hasSourceState x:B ; s:hasTargetState x:P2 . x:PB s:contains x:B , x:t2 .
                """;
        String y = segment.replace("x:", "y:").replace("a a:GeneralAbstractState", "a s:DoState ; a:implements x:B")
                .replace("y:t2 a s:DoTransition", "y:t2 a s:DoTransition ; a:implements x:t2")
                + "y:C a:implements x:C . y:P1 a:implements x:P1 . y:P2 a:implements x:P2 .\n";
        for (String[] c : new String[][] {{"valid", "S>C A-t1>P1 C>E"}, {"valid", "S>C A-t1>D D>P1 C>E"}, {"B4", "S>C A>P1 C>E"}}) {
            String extra = c[1].contains("D") ? y.replace("s:contains y:A ;", "s:contains y:A , y:D ;") : y;
            VerificationReport r = Models.verify(open("A std:t1 Z", segment), Models.impl(c[1], extra));
            assertEquals(c[0], broken(r), r.toString());
        }
    }
}
