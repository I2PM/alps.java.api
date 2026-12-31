package net.i2pm.alps.verification;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import java.util.List;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The examples of section 5 of the design document, and the corners found while building. */
class BehaviorRulesTest {

    /** The rules broken, or "valid", or "not fully checked". */
    static String broken(VerificationReport report) {
        if (report.result() != VerificationReport.Result.NOT_VALID) return report.result().text();
        return report.findings(Severity.ERROR).stream().map(Finding::rule).distinct().sorted().collect(Collectors.joining(" "));
    }

    @ParameterizedTest(name = "{0} | {1}")
    @CsvSource(delimiter = '|', textBlock = """
            # B4 every exit
            A std:t1 B; A std:t2 C | S>A A-t1>B A-t2>C B>E C>E          | valid
            A std:t1 B; A std:t2 C | S>A A-t1>B B>E B>C C>E             | B4
            # B5 trigger
            A trigger:t1 B         | S>A S>B A-t1>B B>E                 | valid
            A trigger:t1 B         | S>A A-t1>B A-n>D D>E B>E           | B5
            # B6 precedence
            A prec:t1 B            | S>A A-t1>B A-n>E B>E               | valid
            A prec:t1 B            | S>A S>B A-t1>B B>E                 | B6
            # B7 standard, with additional states
            A std:t1 B             | S>A A-t1>D D>B B>E                 | valid
            A std:t1 B             | S>A S>B A-t1>B B>E                 | B7
            # B8 additional exits
            A std:t1 B             | S>A A-t1>B A-n>D D>B B>E           | valid
            A std:t1 B             | S>A A-t1>B A-n>D D>A B>E           | valid
            A trigger:t1 B         | S>A A-t1>B A-n>E B>E               | B5
            A std:t1 B; A std:t2 C | S>A A-t1>B A-t2>C A-n>D D>A B>E C>E | valid
            A std:t1 B; A std:t2 C | S>A A-t1>B A-t2>C A-n>D D>B D>C B>E C>E | valid
            A std:t1 B; A std:t2 C | S>A A-t1>B A-t2>C A-n>D D>C D>E B>E C>E | B7
            A std:t1 B; A std:t2 C | S>A A-t1>B A-t2>C A-n>D D>C B>E C>E | valid
            A std:t1 B; A std:t2 C | S>A A-t1>B A-t2>C A-n>D D>E B>E C>E | B7
            A trigger:t1 B; A trigger:t2 C | S>A A-t1>B A-t2>C A-n>D D>E B>E C>E | B5
            A std:t1 B; A std:t2 C; B trigger:t3 F | S>A A-t1>B A-t2>C B-t3>F A-n>F F>E C>E | B7
            A prec:t1 B; A prec:t2 C | S>A A-t1>B A-t2>C A-n>D D>E B>E C>E | valid
            # Next to a precedence, additional exits still follow the rule; the exit of X itself may lead anywhere
            A std:t1 B; A prec:t2 C | S>A A-t1>B A-t2>C A-n>E B>E C>E   | B7
            A std:t1 B; A prec:t2 C | S>A A-t1>B A-t2>C A-n>D D>C B>E C>E | valid
            A std:t1 B; A prec:t2 C | S>A A-t1>B A-t2>D D>C D>E B>E C>E | valid
            # B9 final
            A final:t1 B           | S>A A-t1>B B>C C>E                 | valid
            A final:t1 B           | S>A A-t1>D D>B B>E                 | B9
            A final:t1 B           | S>A A-t1>B A-n>A B>E               | valid
            A final:t1 B           | S>A A-t1>B A-n>D D>B B>E           | valid
            A final:t1 B           | S>A A-t1>B A-n>E B>E               | B9
            A final:t1 B           | S>A S>B A-t1>B B>E                 | B9
            A final:t1 B; F std:t2 B | S>A S>F A-t1>D D>B F-t2>B B>E    | B9
            A final:t1 B; F std:t2 B | S>A S>F A-t1>B F-t2>D D>B B>E    | valid
            # B10 flow restrictor
            B restrict:r A         | S>A A>B B>E                        | valid
            B restrict:r A         | S>A A>B B>A B>E                    | B10
            B restrict:r A         | S>B B>D D>A A>E                    | B10
            A restrict2:r B        | S>B B>D D>A A>E                    | B10
            A restrict:r B         | S>B B>D D>A A>E                    | valid
            # B11 one state for two
            A std:t1 B             | S>A_B A_B>E                        | valid
            A final:t1 B           | S>A_B A_B-t1>E                     | B11 B9
            A restrict:r B         | S>A_B A_B>E                        | B11
            A std:t1 B; B std:t2 C | S>A_B A_B-t2>C C>E                 | valid
            A std:t1 B; B std:t2 C | S>A_B A_B-t2>E A_B>C C>E           | B7
            # B12 to a group
            A trigger:t1 {B,C}     | S>A A-t1>C C>B B>E                 | valid
            A trigger:t1 {B,C}     | S>A S>C A-t1>B B>E C>E             | B12
            # B13 from a group
            {A,B} std:t1 C         | S>A A>B B-t1>C C>E                 | valid
            {A,B} std:t1 C         | S>A S>B A-t1>C B-t1>C C>E          | B13
            {A,B} std:t1 C         | S>A A>B B-t1>C B-n>E C>E           | B13
            # B16 reachable
            A trigger:t1 B         | S>A S>B A-t1>D D>A D>B B>E         | valid
            A trigger:t1 B         | S>A S>B A-t1>D D>A B>E             | B16
            A trigger:t1 B         | S>A A-t1>D D>B D>D2 D2>D2 B>E      | valid
            A trigger:t1 B         | S>A A-t1>D D>D A-n>B B>E           | B16
            A trigger:t1 B         | S>A A-t1>B A-n>D D>D B>E           | valid
            A prec:t1 B            | S>A A-t1>D D>E A-n>B B>E           | B16
            # M4 several states for one
            A trigger:t1 B         | S>A S>A2 A-t1>B A2-t1>B B>E        | valid
            A trigger:t1 B         | S>A S>A2 A-t1>B A2-t1>E B>E        | B5
            A trigger:t1 B         | S>A S>A2 A-t1>B A2>B B>E           | B4
            # M2
            A std:t1 B             | S>A A-t1>D D>E                     | M2
            # Several ways to B in X: one of them is enough
            A std:t1 B; F std:t2 B | S>A S>F A-t1>B F-t2>B B>E          | valid
            A std:t1 B; F std:t2 B | S>A S>F S>B A-t1>B F-t2>B B>E      | B7
            {A,F} std:t1 B; C std:t2 B | S>A S>C A>F F-t1>B C-t2>B B>E  | valid
            {A,F} std:t1 B; C std:t2 B | S>A S>C A>F A>B F-t1>B C-t2>B B>E | B13
            """)
    void examples(String rules, String behavior, String expected) {
        VerificationReport report = Models.verify(Models.spec(rules, ""), Models.impl(behavior, ""));
        assertEquals(expected, broken(report), report.toString());
    }

    private static String check(String rules, String specExtra, String behavior, String implExtra) {
        VerificationReport report = Models.verify(Models.spec(rules, specExtra), Models.impl(behavior, implExtra));
        return broken(report);
    }

    /** B1: do stays do. */
    @Test
    void stateTypes() {
        assertEquals("valid", check("A", "x:A a a:AbstractDoState .", "S>A A>E", ""));
        assertEquals("B1", check("A", "x:A a a:AbstractSendState .", "S>A A>E", ""));
    }

    /** B2: how many states may implement one. */
    @Test
    void bounds() {
        String oneToTwo = "x:A a:implementationLowerBound 1 ; a:implementationUpperBound 2 .";
        assertEquals("valid", check("A", oneToTwo, "S>A A>A2 A2>E", ""));
        assertEquals("B2", check("A", oneToTwo, "S>A A>A2 A2>A3 A3>E", ""));
        assertEquals("B2", check("A", "x:A a s:DoState .", "S>A A>A2 A2>E", ""));
        assertEquals("B2", check("A", "x:A a:implementationLowerBound 2 .", "S>A A>E", ""));
        assertEquals("valid", check("A", "", "S>A A>A2 A2>A3 A3>E", ""));
        assertEquals("not fully checked", check("A", "x:A a:implementationLowerBound 3 ; a:implementationUpperBound 2 .", "S>A A>E", ""));
    }

    /** B2: a bound is a whole number in the digits 0-9, whatever its datatype; anything else is no bound. */
    @Test
    void boundsInPlainDigits() {
        assertEquals("B2", check("A", "x:A a:implementationLowerBound \" +2 \" .", "S>A A>E", ""));
        for (String noNumber : List.of("\u0662", "\uFF12", "2.0", "2_0", "99999999999")) {
            assertEquals("valid", check("A", "x:A a:implementationLowerBound \"" + noNumber + "\" .", "S>A A>E", ""), noNumber);
        }
    }

    /** B2: an optional state may be left out; the order of its neighbours still holds. */
    @Test
    void optionalState() {
        String optional = "x:B a:implementationLowerBound 0 .";
        assertEquals("valid", check("A std:t1 B; B std:t2 C", optional, "S>A A-t1>C C>E", ""));
        assertEquals("valid", check("A std:t1 B; B std:t2 C", optional, "S>A A-t1>B B-t2>C C>E", ""));
        assertEquals("B7", check("A std:t1 B; B std:t2 C", optional, "S>A S>C A-t1>C C>E", ""));
        assertEquals("not fully checked", check("A std:t1 B; B std:t2 C; B std:t3 F", optional, "S>A A-t1>C A-n>F C>E F>E", ""));
    }

    /** B3. */
    @Test
    void cycles() {
        String noCycle = "x:A a:cycleAllowed false .";
        assertEquals("valid", check("A", noCycle, "S>A A>D D>E", ""));
        assertEquals("B3", check("A", noCycle, "S>A A>D D>A D>E", ""));
        assertEquals("valid", check("A", "x:A a:cycleAllowed true .", "S>A A>D D>A D>E", ""));
    }

    /** B11: standard and finalized states stay as they are. */
    @Test
    void onlyAbstractStatesAreMerged() {
        assertEquals("B11", check("A std:t1 B", "x:A a s:DoState .", "S>A_B A_B>E", ""));
        assertEquals("B11", check("A; B", "x:A a a:GeneralAbstractState , a:FinalizedState .", "S>A_B A_B>E", "").replace("B11 B14", "B11"));
    }

    /** B14. */
    @Test
    void finalizedState() {
        String finalized = "x:A a s:DoState , a:FinalizedState .";
        assertEquals("valid", check("A std:t1 B", finalized, "S>A A-t1>B B>E", ""));
        assertEquals("B14", check("A std:t1 B", finalized, "S>A A-t1>B A-n>D D>B B>E", ""));
    }

    @Test
    void finalTransitionOfGroupIsAnErrorOfTheSpecification() {
        VerificationReport report = Models.verify(Models.spec("A final:t1 {B,C}", ""), Models.impl("S>A A-t1>B B>C C>E", ""));
        assertEquals(1, report.findings(Severity.SPECIFICATION_ERROR).size());
        assertEquals(VerificationReport.Result.NOT_FULLY_CHECKED, report.result());
    }

    /** A placeholder needs no link and demands nothing. */
    @Test
    void placeholder() {
        String placeholder = "x:B a a:StatePlaceHolder .";
        assertEquals("valid", check("A std:t1 B", placeholder, "S>A A-t1>E", ""));
        assertEquals("valid", check("B std:t1 A", placeholder, "S>A A>E", ""));
    }

    /** The state B of X is its initial state: nothing has to come before it, although A leads back to it. */
    @Test
    void initialStateMayComeFirst() {
        assertEquals("valid", check("B std:t1 A; A std:t2 B; A std:t3 C",
                "x:B a a:GeneralAbstractState , s:InitialStateOfBehavior .", "S>B B-t1>A A-t2>B A-t3>C C>E", ""));
    }

    @Test
    void examplePathAndNames() {
        VerificationReport report = Models.verify(Models.spec("A trigger:t1 B", ""),
                Models.impl("S>A A-t1>B A-n>D D>E B>E", "y:D s:hasModelComponentLabel \"User\\ncancel\"@en ."));
        Finding f = report.findings(Severity.ERROR).getFirst();
        assertEquals(List.of("S", "A", "User cancel", "E"), f.path());
        assertTrue(f.message().contains("can end without \"B\""), f.message());
    }

    @Test
    void advice() {
        VerificationReport report = Models.verify(Models.spec("A advice:t1 B", ""), Models.impl("S>A S>B A>E B>E", ""));
        assertEquals(VerificationReport.Result.VALID, report.result());
        assertEquals("B15", report.findings(Severity.NOTE).getFirst().rule());
    }

    @Test
    void unsupportedIsNeverValid() {
        assertEquals("not fully checked", check("A std:t1 B", "", "S>A A-t1>D D>B B>E", "y:D a s:StateReference ."));
        assertEquals("not fully checked", check("A", "x:PB a s:SubjectBehavior . x:X s:contains x:PX . x:PX a a:SubjectExtension ; a:extends x:Missing .", "S>A A>E", ""));
        assertEquals("not fully checked", check("A", "x:X s:contains x:Q . x:Q a a:SomethingNew .", "S>A A>E", ""));
    }

    /** An endless loop beside the way to B is allowed, but good to know. */
    @Test
    void endlessLoopIsANote() {
        VerificationReport report = Models.verify(Models.spec("A trigger:t1 B", ""), Models.impl("S>A A-t1>D D>B D>D2 D2>D2 B>E", ""));
        assertEquals(VerificationReport.Result.VALID, report.result());
        assertEquals("B16", report.findings(Severity.NOTE).getFirst().rule());
    }

    /** A state that implements something but is never reached. */
    @Test
    void unreachable() {
        VerificationReport report = Models.verify(Models.spec("A", ""), Models.impl("S>E A>E", ""));
        assertEquals(1, report.findings(Severity.WARNING).size(), report.toString());
    }
}
