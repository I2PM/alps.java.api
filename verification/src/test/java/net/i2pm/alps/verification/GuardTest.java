package net.i2pm.alps.verification;

import org.junit.jupiter.api.Test;

import java.util.List;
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

    /** The guard on an extension of its own, on a layer with this priority. */
    private static String onLayer(String prefix, String guard, int priority) {
        return "%1$s%2$sX a a:GuardExtension ; a:extends %1$sP ; s:containsBehavior %1$s%2$s .\n%1$sL%2$s a a:GuardLayer ; s:contains %1$s%2$sX ; s:hasPriorityNumber %3$d .\n"
                .formatted(prefix, guard, priority) + "%1$s%3$s s:contains %1$s%2$sX , %1$sL%2$s .\n".formatted(prefix, guard, prefix.equals("x:") ? "X" : "Y");
    }

    private static String layered(String prefix, String text, String guard, int priority) {
        String at = prefix + "P s:containsBehavior " + prefix + guard + " .\n";
        assertTrue(text.contains(at), text);
        return text.replace(at, "") + onLayer(prefix, guard, priority);
    }

    private static String rules(String x, String y) {
        VerificationReport r = Models.verify(x, y);
        List<Finding> errors = r.findings(Severity.ERROR);
        return errors.isEmpty() ? r.result().toString() : String.join(" ", new java.util.TreeSet<>(errors.stream().map(Finding::rule).toList())) ;
    }

    private static final String OWN = Models.implGuard("G", "F1-t8>H1 H1-t9>R", "") + "y:F1 a:implements x:F . y:G a:implements x:G .\n";

    /** Rule B24: a guard interrupts another one if its layer has the higher priority (the smaller number). */
    @Test
    void aGuardInterruptsAGuardOfTheSpecification() {
        String x = Models.spec("A prec:t1 B", Models.specGuard("G", "F std:t8 H; H std:t9 R", ""));
        String y = "S>A A-t1>B B>E";
        for (String end : new String[] {"W1>WK", "W1>JS", "W1>W2 W2>W1"}) {
            String own = Models.impl(y, OWN + Models.implGuard("W", end, ""));
            assertEquals("NOT_FULLY_CHECKED", rules(x, own), end);
            assertEquals("B7", rules(x, layered("y:", layered("y:", own, "G", 2), "W", 1)).replace("B16", "B7"), end);
            assertEquals("VALID", rules(x, layered("y:", layered("y:", own, "G", 1), "W", 2)), end);
            assertEquals("VALID", rules(x, layered("y:", layered("y:", own, "G", 2), "W", 2)), end);
        }
        // It returns, or it is active in S only.
        for (String[] w : new String[][] {{"W1>R", ""}, {"W1>WK", "S"}}) {
            assertEquals("VALID", rules(x, layered("y:", layered("y:", Models.impl(y, OWN + Models.implGuard("W", w[0], w[1])), "G", 2), "W", 1)));
        }
        // Nothing is skipped: X only says that H comes after F, if at all.
        String loose = Models.spec("A prec:t1 B", Models.specGuard("G", "F prec:t8 H; H prec:t9 R", ""));
        assertEquals("VALID", rules(loose, layered("y:", layered("y:", Models.impl(y, OWN + Models.implGuard("W", "W1>WK", "")), "G", 2), "W", 1)));
    }

    @Test
    void theSpecificationHasBothGuards() {
        String second = "x:P s:containsBehavior x:V .\nx:V a s:GuardBehavior ; s:hasInitialState x:V1 ; s:contains x:V1 , x:V2 , x:v .\n"
                + "x:V1 a s:DoState . x:V2 a s:DoState , s:EndState . x:v a s:DoTransition ; s:hasSourceState x:V1 ; s:hasTargetState x:V2 .\n";
        String x = Models.spec("A prec:t1 B", Models.specGuard("G", "F std:t8 H; H std:t9 R", "") + second);
        String y = layered("y:", layered("y:", Models.impl("S>A A-t1>B B>E", OWN + Models.implGuard("V", "V1>VK", "")
                + "y:V a:implements x:V . y:V1 a:implements x:V1 . y:VK a:implements x:V2 . y:VT0 a:implements x:v .\n"), "G", 2), "V", 1);
        assertEquals("VALID", rules(layered("x:", layered("x:", x, "G", 2), "V", 1), y));
        assertEquals("B26 B7", rules(layered("x:", layered("x:", x, "G", 1), "V", 2), y));
        // B26: the order alone counts, even if nothing is skipped. X without an order demands none.
        String loose = Models.spec("A prec:t1 B", Models.specGuard("G", "F prec:t8 H; H prec:t9 R", "") + second);
        assertEquals("B26", rules(layered("x:", layered("x:", loose, "G", 1), "V", 2), y));
        assertEquals("VALID", rules(layered("x:", layered("x:", loose, "G", 2), "V", 1), y));
        assertEquals("VALID", rules(layered("x:", layered("x:", loose, "G", 2), "V", 2), y.replace("s:hasPriorityNumber 2", "s:hasPriorityNumber 1")));
        assertEquals("B26", rules(layered("x:", layered("x:", loose, "G", 2), "V", 1), y.replace("s:hasPriorityNumber 2", "s:hasPriorityNumber 1")));
        assertEquals("NOT_FULLY_CHECKED", rules(layered("x:", layered("x:", loose, "G", 2), "V", 1), y.replace(" ; s:hasPriorityNumber 2", "")));
        assertEquals("NOT_FULLY_CHECKED", rules(x, y));
    }

    /** A macro is interrupted together with the state that calls it. */
    @Test
    void aGuardInterruptsAMacroOfTheSpecification() {
        String x = Models.spec("A prec:t1 B", "x:P s:containsBehavior x:M .\nx:A s:referencesMacroBehavior x:M .\n"
                + "x:M a s:MacroBehavior ; s:hasInitialState x:C ; s:contains x:C , x:D , x:t8 .\nx:C a s:DoState . x:D a s:DoState .\n"
                + "x:t8 a a:TriggerDoTransition ; s:hasSourceState x:C ; s:hasTargetState x:D .\n");
        String own = Models.implMacro("M", "C1-t8>D1 D1>R") + Models.calls("A", "M") + "y:M a:implements x:M . y:D1 a:implements x:D .\n";
        String y = "S>A A-t1>B B>E";
        assertEquals("VALID", rules(x, Models.impl(y, own)));
        assertEquals("B5", rules(x, Models.impl(y, own + Models.implGuard("W", "W1>WK", ""))));
        assertEquals("B5", rules(x, Models.impl(y, own + Models.implGuard("W", "W1>JB", "A"))));
        // The macro is called again, or it is not interrupted.
        assertEquals("VALID", rules(x, Models.impl(y, own + Models.implGuard("W", "W1>JA", ""))));
        assertEquals("VALID", rules(x, Models.impl(y, own + Models.implGuard("W", "W1>JS", "A"))));
        assertEquals("VALID", rules(x, Models.impl(y, own + Models.implGuard("W", "W1>WK", "S"))));        // A timeout of the calling state ends the macro as well, unless X has it or the macro is called again.
        String timeout = "y:T3 a s:DayTimeTimerTransition .\n";
        assertEquals("B5", rules(x, Models.impl(y + " A>B", own + timeout)));
        assertEquals("VALID", rules(x, Models.impl(y + " A>S", own + timeout)));
        String too = Models.spec("A prec:t1 B; A std:t5 B", x.substring(x.indexOf("x:P s:containsBehavior"))).replace("x:t5 a s:DoTransition", "x:t5 a s:DayTimeTimerTransition");
        assertEquals("VALID", rules(too, Models.impl(y + " A-t5>B", own + timeout)));
        // A macro in a macro is interrupted with it.
        String inner = "x:P s:containsBehavior x:K .\nx:C s:referencesMacroBehavior x:K .\nx:K a s:MacroBehavior ; s:hasInitialState x:F ; s:contains x:F , x:H , x:t9 .\n"
                + "x:F a s:DoState . x:H a s:DoState .\nx:t9 a a:TriggerDoTransition ; s:hasSourceState x:F ; s:hasTargetState x:H .\n";
        String deep = own + Models.implMacro("K", "F1-t9>H1 H1>R2") + Models.calls("C1", "K") + "y:K a:implements x:K .\n";
        assertEquals("VALID", rules(x + inner, Models.impl(y, deep)));
        VerificationReport r = Models.verify(x + inner, Models.impl(y + " A>B", deep + timeout));
        assertTrue(r.toString().contains("\"K\" is given up without \"H\"") && r.toString().contains("\"M\" is given up without \"D\""), r.toString());
    }

    private static String only(String element) {
        return "x:" + element + " a:additionalGuardsAllowed false .\n";
    }

    /** Rule B25: where the specification says so, only its own guards may interrupt. */
    @Test
    void theSpecificationForbidsAdditionalGuards() {
        String x = Models.spec("A prec:t1 B", "");
        String y = "S>A A-t1>B B>E";
        String returns = Models.impl(y, Models.implGuard("W", "W1>R", ""));
        assertEquals("VALID", rules(x, returns));
        assertEquals("VALID", rules(x + only("A").replace("false", "true"), returns));
        assertEquals("VALID", rules(x + only("A"), Models.impl(y, "")));
        for (String place : new String[] {"A", "PB", "P"}) {
            assertEquals("B25", rules(x + only(place), returns), place);
            // S implements nothing, so it is protected only with the behavior or subject.
            assertEquals(place.equals("A") ? "VALID" : "B25", rules(x + only(place), Models.impl(y, Models.implGuard("W", "W1>R", "S"))), place);
            assertEquals("B25", rules(x + only(place), Models.impl(y, Models.implGuard("W", "W1>R", "A"))), place);
        }
        VerificationReport r = Models.verify(x + only("PB"), returns);
        assertEquals(1, r.findings(Severity.ERROR).size(), r.toString());
        // A subject without a behavior can forbid guards, too.
        String empty = "x:X a s:PASSProcessModel ; s:contains x:P .\nx:P a a:AbstractSubject .\n";
        assertEquals("B25", rules(empty + only("P"), returns));
        // Where the property is not understood, the result is not "valid".
        assertEquals("NOT_FULLY_CHECKED", rules(x + only("t1"), returns));
    }

    /** Rule B25: guards of X stay allowed, but only where X has them. */
    @Test
    void guardsOfTheSpecificationStayAllowed() {
        String y = "S>A A-t1>B B>E";
        String guard = "F std:t8 H; H std:t9 R";
        String whole = Models.impl(y, OWN);
        for (String place : new String[] {"A", "PB", "P", "G", "F"}) {
            assertEquals("VALID", rules(Models.spec("A prec:t1 B", Models.specGuard("G", guard, "")) + only(place), whole), place);
        }
        String onA = Models.spec("A prec:t1 B", Models.specGuard("G", guard, "A"));
        assertEquals("VALID", rules(onA + only("A"), whole));
        assertEquals("B25", rules(onA + only("B"), whole));
        // The guard itself is protected against guards on a higher layer.
        String x = Models.spec("A prec:t1 B", Models.specGuard("G", guard, ""));
        String both = Models.impl(y, OWN + Models.implGuard("W", "W1>R", ""));
        for (String place : new String[] {"G", "F"}) {
            assertEquals("B25", rules(x + only(place), layered("y:", layered("y:", both, "G", 2), "W", 1)), place);
            assertEquals("VALID", rules(x + only(place), layered("y:", layered("y:", both, "G", 1), "W", 2)), place);
            assertEquals("NOT_FULLY_CHECKED", rules(x + only(place), both), place);
        }
    }

    /** Rule B25: a macro is protected with the state that calls it, or on its own. */
    @Test
    void aProtectedMacro() {
        String x = Models.spec("A prec:t1 B", Models.specMacro("M", "A", "C", "C std:t8 R"));
        String own = Models.implMacro("M", "C1-t8>R") + Models.calls("A", "M") + "y:M a:implements x:M . y:C1 a:implements x:C .\n";
        String y = "S>A A-t1>B B>E";
        String all = Models.impl(y, own + Models.implGuard("W", "W1>R", ""));
        assertEquals("VALID", rules(x, all));
        for (String place : new String[] {"A", "M", "C"}) {
            assertEquals("B25", rules(x + only(place), all), place);
            assertEquals("B25", rules(x + only(place), Models.impl(y, own + Models.implGuard("W", "W1>R", "A"))), place);
            assertEquals("VALID", rules(x + only(place), Models.impl(y, own + Models.implGuard("W", "W1>R", "S"))), place);
        }
        // Y calls the macro of X itself.
        String direct = Models.impl(y, "y:A s:referencesMacroBehavior x:M .\n");
        assertEquals("B25", rules(x + only("M"), direct + Models.implGuard("W", "W1>R", "")));
        assertEquals("NOT_FULLY_CHECKED", rules(x, direct + Models.implGuard("W", "W1>WK", "")));
    }

    /** Two layers with one number get a warning. */
    @Test
    void layersWithTheSamePriority() {
        String x = Models.spec("A prec:t1 B", Models.specGuard("G", "F std:t8 H; H std:t9 R", ""));
        String own = Models.impl("S>A A-t1>B B>E", OWN + Models.implGuard("W", "W1>R", ""));
        for (int g = 1; g <= 2; g++) {
            VerificationReport r = Models.verify(x, layered("y:", layered("y:", own, "G", g), "W", 2));
            assertEquals(g == 2, r.findings(Severity.WARNING).stream().anyMatch(f -> f.rule().equals("B24")), r.toString());
        }
    }

    /** A guard limited to certain states can name states inside another guard. It is active when one of them is the current state. */
    @Test
    void aGuardGuardsStatesOfAnotherGuard() {
        String x = Models.spec("A prec:t1 B", Models.specGuard("G", "F std:t8 H; H std:t9 R", ""));
        for (String state : new String[] {"F1", "H1"}) {
            String own = Models.impl("S>A A-t1>B B>E", OWN + Models.implGuard("W", "W1>WK", state));
            assertEquals("B7", rules(x, layered("y:", layered("y:", own, "G", 2), "W", 1)), state);
            assertEquals("VALID", rules(x, layered("y:", layered("y:", own, "G", 1), "W", 2)), state);
            assertEquals("NOT_FULLY_CHECKED", rules(x, own), state);
        }
        String back = Models.impl("S>A A-t1>B B>E", OWN + Models.implGuard("W", "W1>R", "F1"));
        String above = layered("y:", layered("y:", back, "G", 2), "W", 1);
        assertEquals("VALID", rules(x, above));
        assertEquals("B25", rules(x + only("F"), above));
        assertEquals("VALID", rules(x + only("H"), above));
        assertEquals("VALID", rules(x + only("F"), layered("y:", layered("y:", back, "G", 1), "W", 2)));
    }

    @Test
    void theSpecificationGuardsStatesOfAnotherGuard() {
        String second = "x:P s:containsBehavior x:V .\nx:V a s:GuardBehavior ; s:hasInitialState x:V1 ; s:contains x:V1 , x:V2 , x:v ; s:guardsState x:F .\n"
                + "x:V1 a s:DoState . x:V2 a s:DoState , s:EndState . x:v a s:DoTransition ; s:hasSourceState x:V1 ; s:hasTargetState x:V2 .\n";
        String x = layered("x:", layered("x:", Models.spec("A prec:t1 B", Models.specGuard("G", "F std:t8 H; H std:t9 R", "") + second), "G", 2), "V", 1);
        String link = "y:V a:implements x:V . y:V1 a:implements x:V1 . y:VK a:implements x:V2 . y:VT0 a:implements x:v .\n";
        String[][] cases = {{"F1", "VALID"}, {"H1", "B22 B7"}, {"F1,H1", "B7"}, {"A", "B22 B8"}};
        for (String[] c : cases) {
            String y = Models.impl("S>A A-t1>B B>E", OWN + Models.implGuard("V", "V1>VK", c[0]) + link);
            assertTrue(rules(x, layered("y:", layered("y:", y, "G", 2), "V", 1)).startsWith(c[1].split(" ")[0]), c[0] + Models.verify(x, layered("y:", layered("y:", y, "G", 2), "V", 1)));
        }
    }

    @Test
    void aGuardGuardsStatesOfAMacro() {
        String x = Models.spec("A prec:t1 B", Models.specMacro("M", "A", "C", "C std:t8 D; D std:t9 R"));
        String own = Models.implMacro("M", "C1-t8>D1 D1-t9>R") + Models.calls("A", "M") + "y:M a:implements x:M . y:C1 a:implements x:C . y:D1 a:implements x:D .\n";
        String y = "S>A A-t1>B B>E";
        assertEquals("VALID", rules(x, Models.impl(y, own)));
        assertEquals("B7", rules(x, Models.impl(y, own + Models.implGuard("W", "W1>WK", "C1"))));
        assertEquals("B7", rules(x, Models.impl(y, own + Models.implGuard("W", "W1>JB", "D1"))));
        assertEquals("VALID", rules(x, Models.impl(y, own + Models.implGuard("W", "W1>JA", "D1"))));
        assertEquals("VALID", rules(x, Models.impl(y, own + Models.implGuard("W", "W1>R", "D1"))));
        assertEquals("B25", rules(x + only("D"), Models.impl(y, own + Models.implGuard("W", "W1>R", "D1"))));
        assertEquals("B25", rules(x + only("A"), Models.impl(y, own + Models.implGuard("W", "W1>R", "D1"))));
        assertEquals("VALID", rules(x + only("C"), Models.impl(y, own + Models.implGuard("W", "W1>R", "D1"))));
    }

    /** The normal behavior on a layer with this priority. */
    private static String base(String prefix, String text, int priority) {
        return text + "%1$sL0 a s:ModelLayer , a:ModelLayer ; s:contains %1$sP ; s:hasPriorityNumber %2$d .\n%1$s%3$s s:contains %1$sL0 .\n"
                .formatted(prefix, priority, prefix.equals("x:") ? "X" : "Y");
    }

    /** Rule B27: a guard below the normal behavior never becomes active. */
    @Test
    void aGuardBelowTheNormalBehavior() {
        String x = Models.spec("A std:t1 B", "");
        String y = "S>A A-t1>B B>E";
        String ends = layered("y:", Models.impl(y, Models.implGuard("W", "W1>WK", "")), "W", 5);
        assertEquals("B7", rules(x, ends));
        assertEquals("B7", rules(x, base("y:", ends, 6)));
        assertEquals("VALID", rules(x, base("y:", ends, 4)));
        assertTrue(Models.verify(x, base("y:", ends, 4)).findings(Severity.WARNING).stream().anyMatch(f -> f.rule().equals("B27")));
        assertTrue(Models.verify(x, base("y:", ends, 5)).toString().contains("is not clear"));
        // Another layer of the normal behavior lies above the guard.
        assertTrue(Models.verify(x, base("y:", ends, 6) + "y:L2 a a:ModelLayer ; s:contains y:P ; s:hasPriorityNumber 2 . y:Y s:contains y:L2 .\n")
                .toString().contains("is not clear"));
        // It does not count as an additional guard either.
        assertEquals("B25", rules(x + only("A"), base("y:", ends, 6)).replace("B25 B7", "B25"));
        assertEquals("VALID", rules(x + only("A"), base("y:", ends, 4)));
        assertEquals("VALID", rules("x:X a s:PASSProcessModel ; s:contains x:P .\nx:P a a:AbstractSubject ; a:additionalGuardsAllowed false .\n", base("y:", ends, 4)));
    }

    @Test
    void aDeactivatedGuardFulfilsAndDemandsNothing() {
        String x = layered("x:", Models.spec("A prec:t1 B", Models.specGuard("G", "F std:t8 H; H std:t9 R", "")), "G", 5);
        String y = "S>A A-t1>B B>E";
        String own = layered("y:", Models.impl(y, OWN), "G", 5);
        assertEquals("VALID", rules(base("x:", x, 6), base("y:", own, 6)));
        assertEquals("B22", rules(base("x:", x, 6), base("y:", own, 4)));
        assertTrue(Models.verify(base("x:", x, 6), base("y:", own, 4)).toString().contains("but it is deactivated"));
        assertEquals("B22", rules(base("x:", x, 6), Models.impl(y, "")));
        assertEquals("VALID", rules(base("x:", x, 4), Models.impl(y, "")));
        assertEquals("VALID", rules(base("x:", x, 4), base("y:", own, 4)));
        // X does not really have the guard, so it is an additional one in Y.
        assertEquals("B25", rules(base("x:", x, 4) + only("A"), base("y:", own, 6)));
        assertEquals("VALID", rules(base("x:", x, 6) + only("A"), base("y:", own, 6)));
    }
}
