package net.i2pm.alps.verification;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static net.i2pm.alps.verification.BehaviorRulesTest.broken;
import static net.i2pm.alps.verification.Models.implGuard;
import static net.i2pm.alps.verification.Models.specGuard;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Rules B20 to B23. */
class GuardTest {

    private static final String LINK = "y:M a:implements x:XG .\n";

    private static VerificationReport check(String expected, String spec, String impl) {
        VerificationReport report = Models.verify(spec, impl);
        assertEquals(expected, broken(report), report.toString());
        return report;
    }

    // ---------------------------------------------------------------- B20 and B23: only Y has a guard

    @ParameterizedTest(name = "{0} | {1} | {2} | {3}")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = true, textBlock = """
            # rules of X    | behavior of Y              | its guard      | guards   | result
            # returning changes nothing
            A std:t1 B      | S>A A-t1>D D>B B>E         | D1>D2 D2>R     |          | valid
            A std:t1 B      | S>A A-t1>D D>B B>E         | D1>D2 D2>D1 D2>R |        | valid
            # ending or jumping behind B skips it
            A std:t1 B      | S>A A-t1>D D>B B>E         | D1>K           |          | B7
            A std:t1 B      | S>A A-t1>D D>B B>E         | D1>R D1>K      |          | B7
            A std:t1 B      | S>A A-t1>D D>B B>D3 D3>E   | D1>JD3         |          | B7
            A trigger:t1 B  | S>A A-t1>D D>B B>E         | D1>K           |          | B5
            A trigger:t1 B  | S>A A-t1>B B>E             | D1>K           | A        | B5
            A final:t1 B    | S>A A-t1>B B>E             | D1>K           |          | B9
            # not where B is not pending
            A std:t1 B      | S>A A-t1>D D>B B>D3 D3>E   | D1>K           | S,B,D3   | valid
            A std:t1 B      | S>A A-t1>D D>B B>D3 D3>E   | D1>K           | D        | B7
            # jumping to D: fine after A, but before A it lets B come without A
            A std:t1 B      | S>A A-t1>D D>B B>E         | D1>JD          | A,D      | valid
            A std:t1 B      | S>A A-t1>D D>B B>E         | D1>JD          |          | B7
            A trigger:t1 B  | S>A A-t1>D D>B B>E         | D1>JD          |          | valid
            A prec:t1 B     | S>A A-t1>D D>B B>E         | D1>JD          |          | B6
            A prec:t1 B     | S>A A-t1>D D>B B>E         | D1>K           |          | valid
            # back to A, or to the start
            A std:t1 B      | S>A A-t1>D D>B B>E         | D1>JA          |          | valid
            A std:t1 B      | S>A A-t1>D D>B B>E         | D1>JS          |          | valid
            # flow restrictor: from B back to C through the guard
            B restrict:r C  | S>C C>B B>E                | D1>R           |          | valid
            B restrict:r C  | S>C C>B B>E                | D1>JC          |          | B10
            B restrict:r C  | S>C C>B B>E                | D1>JC          | S        | valid
            # a subject in an end state is not terminated yet, so a guard can still interrupt it
            B restrict:r C  | S>C C>B B>E                | D1>JC          | E        | B10
            A std:t1 B      | S>A A-t1>B B>E             | D1>JB          | E        | valid
            A std:t1 B      | S>A A-t1>B B>E             | D1>K           | E        | valid
            # a guard that never comes back is an endless loop
            A std:t1 B      | S>A A-t1>D D>B B>E         | D1>D2 D2>D1    |          | valid
            """)
    void onlyInY(String rules, String behavior, String guard, String guards, String expected) {
        check(expected, Models.spec(rules, ""), Models.impl(behavior, implGuard("M", guard, guards == null ? "" : guards)));
    }

    /** B20: the finding names the guard. */
    @Test
    void theRunShowsTheGuard() {
        VerificationReport report = check("B7", Models.spec("A std:t1 B", ""),
                Models.impl("S>A A-t1>D D>B B>E", implGuard("M", "D1>K", "D")));
        assertTrue(report.findings(Severity.ERROR).getFirst().path().stream().anyMatch(s -> s.startsWith("guard ")), report.toString());
    }

    /** A state from which only a guard leads on is still a dead end. */
    @Test
    void waitingForAGuardIsNoWayOn() {
        check("B7", Models.spec("A std:t1 B", ""), Models.impl("S>A A-t1>D A-t1>B B>E", implGuard("M", "D1>JB", "D")));
    }

    @Test
    void loopsThroughGuards() {
        String spec = Models.spec("A", "x:A a:cycleAllowed false .");
        check("valid", spec, Models.impl("S>A A>E", implGuard("M", "D1>R", "")));
        check("B3", spec, Models.impl("S>A A>E", implGuard("M", "D1>JS", "")));
    }

    @Test
    void finalizedStates() {
        String spec = Models.spec("A std:t1 B", "x:A a a:GeneralAbstractState , a:FinalizedState .");
        String behavior = "S>A A-t1>B B>E";
        check("valid", spec, Models.impl(behavior, implGuard("M", "D1>R", "")));
        check("B23", spec, Models.impl(behavior, implGuard("M", "D1>JA", "A")));
        check("B23 B7", spec, Models.impl(behavior, implGuard("M", "D1>K", "A")));
        check("valid", spec, Models.impl(behavior, implGuard("M", "D1>K", "B")));
    }

    // ---------------------------------------------------------------- B21

    @Test
    void nothingInsideAGuardImplementsTheBehavior() {
        String spec = Models.spec("A std:t1 B", "");
        check("B21", spec, Models.impl("S>A A-t1>B B>E", implGuard("M", "D1>B2 B2>R", "")));
        check("B21 M2", spec, Models.impl("S>A A-t1>D D>E", implGuard("M", "D1>B B>R", "")));
        check("B21 B22", Models.spec("A std:t1 B", specGuard("XG", "F std:m1 R", "")), Models.impl("S>A A-t1>F F>B B>E", ""));
    }

    // ---------------------------------------------------------------- B22: X has a guard

    @ParameterizedTest(name = "{0} | {1} | {2} | {3} | {4}")
    @CsvSource(delimiter = '|', ignoreLeadingAndTrailingWhitespace = true, textBlock = """
            # guard of X            | guards | behavior of Y             | its guard        | guards | result
            F std:m1 R              |        | S>A A-t1>D D>B B>C C>E    | F-m1>R           |        | valid
            F std:m1 HK             |        | S>A A-t1>D D>B B>C C>E    | F-m1>HK          |        | valid
            F std:m1 JB             |        | S>A A-t1>D D>B B>C C>E    | F-m1>JB          |        | valid
            F std:m1 JC             |        | S>A A-t1>D D>B B>C C>E    | F-m1>JC          |        | valid
            F std:m1 G; G std:m2 R  |        | S>A A-t1>D D>B B>C C>E    | F-m1>D1 D1>G G-m2>R |     | valid
            # two references to the same state are the same way out, and so are several returns
            F std:m1 JC; F std:m2 G; G std:m3 JC | | S>A A-t1>B B>C C>E   | F-m1>JC F-m2>G G-m3>JC | | valid
            # the content follows the rules
            F std:m1 G; G std:m2 R  |        | S>A A-t1>B B>C C>E        | F-m1>R           |        | M2
            F std:m1 G; G std:m2 R  |        | S>A A-t1>B B>C C>E        | F-m1>G F-n>R G-m2>R |     | B7
            # it must start with the same message
            F std:m1 R              |        | S>A A-t1>B B>C C>E        | D1>F F-m1>R      |        | B22
            # and end in the same ways
            F std:m1 R              |        | S>A A-t1>B B>C C>E        | F-m1>JC          |        | B22
            F std:m1 HK             |        | S>A A-t1>B B>C C>E        | F-m1>HK HK>R     |        | B22
            F std:m1 JC             |        | S>A A-t1>B B>C C>E        | F-m1>JB          |        | B22
            # which states it guards
            F std:m1 HK             |        | S>A A-t1>D D>B B>C C>E    | F-m1>HK          | S,A,B,C,E | B22
            F std:m1 HK             | A      | S>A A-t1>D D>B B>C C>E    | F-m1>HK          | A      | valid
            F std:m1 HK             | A      | S>A A-t1>D D>B B>C C>E    | F-m1>HK          | B      | B22
            # beyond what X requires, it must not skip anything
            F std:m1 HK             | A      | S>A A-t1>D D>B B>C C>E    | F-m1>HK          |        | B7
            F std:m1 HK             | A      | S>A A-t1>D D>B B>C C>E    | F-m1>HK          | A,C    | valid
            """)
    void inBothModels(String xGuard, String xGuards, String behavior, String guard, String guards, String expected) {
        check(expected, Models.spec("A std:t1 B", specGuard("XG", xGuard, xGuards == null ? "" : xGuards) + "x:PB s:contains x:C . x:C a a:GeneralAbstractState ."),
                Models.impl(behavior, LINK + implGuard("M", guard, guards == null ? "" : guards)));
    }

    @Test
    void missingGuard() {
        String spec = Models.spec("A std:t1 B", specGuard("XG", "F std:m1 R", ""));
        String behavior = "S>A A-t1>B B>E";
        check("B22", spec, Models.impl(behavior, ""));
        check("B22", spec, Models.impl(behavior, implGuard("M", "D1>R", "")));
        check("B21 B22", spec, Models.impl(behavior, implGuard("M", "F-m1>R", "")));
    }

    /** After the jump of a guard that X has too, the rules of X go on. */
    @Test
    void afterAPermittedJump() {
        String spec = Models.spec("A std:t1 B; B std:t2 C; C std:t3 H", specGuard("XG", "F std:m1 JC", ""));
        String guard = LINK + implGuard("M", "F-m1>JC", "");
        check("valid", spec, Models.impl("S>A A-t1>B B-t2>C C-t3>H H>E", guard));
        check("B7", spec, Models.impl("S>A A-t1>B B-t2>C C-t3>H C>D D>E H>E", guard));
        // H may only come after C, also if the run got to B2 without A by the guard.
        check("B7", spec, Models.impl("S>A A-t1>B B-t2>C C-t3>H S>H H>E", guard));
    }

    /** Two guards of Y share what the one of X guards. */
    @Test
    void twoGuardsTogether() {
        String spec = Models.spec("A std:t1 B", specGuard("XG", "F std:m1 HK", "A,B"));
        String two = LINK + implGuard("M", "F-m1>HK", "A") + "y:M2 a:implements x:XG .\n";
        String second = implGuard("M2", "F2-m1>H2K", "B").replace("x:HK", "x:HK");
        check("valid", spec, Models.impl("S>A A-t1>B B>E", two + second));
        check("B22", spec, Models.impl("S>A A-t1>B B>E", LINK + implGuard("M", "F-m1>HK", "A")));
    }

    /** As Visio writes it: a plain extension on an extension layer, with the link at the extension. */
    @Test
    void guardExtensions() {
        String behavior = "S>A A-t1>B B>E";
        String spec = extension(Models.spec("A std:t1 B", specGuard("XG", "F std:m1 HK", "")), "x", "a:SubjectExtension");
        String impl = extension(Models.impl(behavior, implGuard("M", "F-m1>HK", "")), "y", "a:SubjectExtension");
        check("valid", spec, impl + "y:Q a:implements x:Q .");
        check("B21 B22 B7", spec, impl);
        check("valid", spec, extension(Models.impl(behavior, implGuard("M", "F-m1>HK", "")), "y", "a:GuardExtension") + "y:Q a:implements x:Q .");
        // It extends nothing, so nobody knows what it guards.
        check("not fully checked", Models.spec("A std:t1 B", ""), Models.impl(behavior, "")
                + "y:Y s:contains y:Q . y:Q a a:GuardExtension .");
    }

    private static String extension(String model, String p, String type) {
        return model.replace(p + ":P s:containsBehavior", p + ":Q s:containsBehavior")
                + "%1$s:%2$s s:contains %1$s:L . %1$s:L a a:ExtensionLayer ; s:contains %1$s:Q . %1$s:Q a %3$s ; a:extends %1$s:P .\n"
                .formatted(p, p.toUpperCase(), type);
    }

    @Test
    void whatIsNotSupported() {
        String spec = Models.spec("A std:t1 B", "");
        String behavior = "S>A A-t1>B B>E";
        check("not fully checked", spec, Models.impl(behavior, implGuard("M", "D1>JMissing", "")));
        check("not fully checked", spec, Models.impl(behavior, implGuard("M", "D1>JD1", "")));
        // A guard of X that cannot be checked does not turn its counterpart into an error.
        check("not fully checked", Models.spec("A std:t1 B", specGuard("XG", "F std:m1 HK", "") + "x:F a s:ChoiceSegment ."
                .replace("x:F a", "x:XG s:contains x:CS . x:CS a")), Models.impl(behavior, LINK + implGuard("M", "F-m1>HK", "")));
    }

    /** Whether a guard that only Y has may interrupt a guard of X depends on their layers, which is not decided yet. */
    @Test
    void aGuardInterruptsAGuardOfTheSpecification() {
        String x = Models.spec("A prec:t1 B", Models.specGuard("G", "F std:t8 H; H std:t9 R", ""));
        String own = Models.implGuard("G", "F1-t8>H1 H1-t9>R", "") + "y:F1 a:implements x:F . y:G a:implements x:G .\n";
        String y = "S>A A-t1>B B>E";
        assertEquals(VerificationReport.Result.VALID, Models.verify(x, Models.impl(y, own)).result());
        assertEquals(VerificationReport.Result.NOT_FULLY_CHECKED, Models.verify(x, Models.impl(y, own + Models.implGuard("W", "W1>WK", ""))).result());
        assertEquals(VerificationReport.Result.VALID, Models.verify(x, Models.impl(y, own + Models.implGuard("W", "W1>R", ""))).result());
        assertEquals(VerificationReport.Result.VALID, Models.verify(x, Models.impl(y, own + Models.implGuard("W", "W1>WK", "S"))).result());
    }
}
