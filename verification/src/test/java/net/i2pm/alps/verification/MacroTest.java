package net.i2pm.alps.verification;

import org.junit.jupiter.api.Test;

import static net.i2pm.alps.verification.BehaviorRulesTest.broken;
import static net.i2pm.alps.verification.Models.calls;
import static net.i2pm.alps.verification.Models.implMacro;
import static net.i2pm.alps.verification.Models.specMacro;
import static org.junit.jupiter.api.Assertions.assertEquals;

/** Rules B17 to B19. */
class MacroTest {

    private static final String RULE = "A std:t1 B";

    private static void check(String expected, String spec, String impl) {
        VerificationReport report = Models.verify(spec, impl);
        assertEquals(expected, broken(report), report.toString());
    }

    private static void implementation(String expected, String rules, String behavior, String extra) {
        check(expected, Models.spec(rules, ""), Models.impl(behavior, extra));
    }

    // ---------------------------------------------------------------- B17: X calls no macro

    /** What the macro does is a detail of the state that calls it, wherever that state is. */
    @Test
    void anyMacroAsADetail() {
        String macro = implMacro("M", "D1>D2 D2>D1 D2>R");
        implementation("valid", RULE, "S>A A-t1>D D>B B>E", calls("D", "M") + macro);
        implementation("valid", RULE, "S>A A-t1>B B>E", calls("A", "M") + calls("B", "M") + macro);
        implementation("valid", RULE, "S>A A-t1>B B>E", calls("B", "M") + macro + "y:B a s:MacroState .");
        implementation("valid", RULE, "S>A A-t1>B B>E", calls("B", "M") + calls("D1", "M") + macro);
        implementation("valid", RULE, "S>D D>A A-t1>B B>D5 D5>E", calls("D", "M") + calls("D5", "M") + macro);
    }

    /** The behavior is still checked around the call. */
    @Test
    void theBehaviorAroundTheCall() {
        String macro = calls("D", "M") + implMacro("M", "D1>R");
        implementation("B7", RULE, "S>A A-t1>D D>B D>E B>E", macro);
        implementation("B7", RULE, "S>A A-t1>D D>B D>E B>E", macro + "y:T3 a s:TimeTransition .");
    }

    @Test
    void nothingInsideAMacroImplementsTheBehavior() {
        implementation("B17 M2", RULE, "S>A A-t1>D D>E", calls("D", "M") + implMacro("M", "D1>B B>R"));
        implementation("B17", RULE, "S>A A-t1>B B>E", calls("B", "M") + implMacro("M", "D1>A2 A2>R"));
        implementation("B17", RULE, "S>A A-t1>B B>E", calls("B", "M") + implMacro("M", "D1-t1>R"));
        // Even if the macro is never called.
        implementation("B17", RULE, "S>A A-t1>B B>E", implMacro("M", "D1>B2 B2>R"));
    }

    /** One finding for a macro, not one for every state in it. */
    @Test
    void reportedOncePerMacro() {
        VerificationReport report = Models.verify(Models.spec(RULE, ""),
                Models.impl("S>A A-t1>B B>E", calls("B", "M") + implMacro("M", "A2>B2 B2>R")));
        assertEquals(1, report.findings(Severity.ERROR).size(), report.toString());
    }

    @Test
    void standAloneMacroAndMacroExtension() {
        String macro = calls("D", "M") + outside(implMacro("M", "D1>R"), "y:Y", "y:P", "y:Q");
        String behavior = "S>A A-t1>D D>B B>E";
        implementation("valid", RULE, behavior, macro + "y:Q a a:StandAloneMacroSubject .");
        implementation("valid", RULE, behavior, macro + "y:Q a a:MacroExtension ; a:extends y:P .");
        implementation("valid", RULE, behavior, macro + """
                y:Q a a:SubjectExtension ; a:extends y:P .
                y:Y s:contains y:L . y:L a a:ExtensionLayer ; s:contains y:Q .""");
    }

    @Test
    void macroThatIsNotAvailable() {
        String spec = Models.spec(RULE, "");
        String impl = Models.impl("S>A A-t1>D D>B B>E", calls("D", "Missing"));
        VerificationReport report = Models.verify(spec, impl);
        assertEquals("valid", broken(report), report.toString());
        assertEquals("M5", report.findings(Severity.WARNING).getFirst().rule());
        assertEquals("M5", broken(Models.verify(spec, impl, Mode.STRICT)));
    }

    // ---------------------------------------------------------------- B18 and B19: X calls a macro

    private static final String SPEC = Models.spec(RULE, specMacro("XM", "A", "F", "F std:m1 G; G std:m2 R"));
    private static final String BEHAVIOR = "S>A A-t1>B B>E";
    private static final String LINK = "y:M a:implements x:XM .\n";

    /** Moves a macro from the subject to one of its own. */
    private static String outside(String macro, String model, String subject, String holder) {
        return macro.replace(subject + " s:containsBehavior", model + " s:contains " + holder + " . " + holder + " s:containsBehavior");
    }

    private static void both(String expected, String macro) {
        check(expected, SPEC, Models.impl(BEHAVIOR, LINK + calls("A", "M") + implMacro("M", macro)));
    }

    /** Calling the macro of X itself, which is only in the file of X. */
    @Test
    void theSameMacro() {
        check("valid", SPEC, Models.impl(BEHAVIOR, "y:A s:referencesMacroBehavior x:XM ."));
        assertEquals("valid", broken(Models.verify(SPEC, Models.impl(BEHAVIOR, "y:A s:referencesMacroBehavior x:XM ."), Mode.STRICT)));
    }

    @Test
    void anotherMacro() {
        check("B18", SPEC, Models.impl(BEHAVIOR, ""));
        check("B18", SPEC, Models.impl(BEHAVIOR, calls("A", "M") + implMacro("M", "D1>R")));
        // The right content, but no link from the macro to XM.
        check("B17 B18", SPEC, Models.impl(BEHAVIOR, calls("A", "M") + implMacro("M", "F-m1>G G-m2>R")));
        // The right macro, called by the wrong state.
        check("B18", SPEC, Models.impl(BEHAVIOR, LINK + calls("B", "M") + implMacro("M", "F-m1>G G-m2>R")));
        String two = SPEC + "x:P s:containsBehavior x:XN . x:XN a s:MacroBehavior .";
        check("B18", two, Models.impl(BEHAVIOR, "y:A s:referencesMacroBehavior x:XN ."));
    }

    @Test
    void anotherMacroThatIsNotAvailable() {
        String impl = Models.impl(BEHAVIOR, calls("A", "Missing"));
        assertEquals("not fully checked", broken(Models.verify(SPEC, impl)));
        assertEquals("M5", broken(Models.verify(SPEC, impl, Mode.STRICT)));
    }

    /** The states of the macro written into the behavior instead. */
    @Test
    void statesOfTheMacroInTheBehavior() {
        check("B17 B18", SPEC, Models.impl("S>A A-t1>F F>B B>E", ""));
    }

    @Test
    void linkedMacrosAreCompared() {
        both("valid", "F-m1>G G-m2>R");
        both("valid", "D1>F F-m1>D2 D2>G G-m2>R");
        both("M2", "F-m1>R");
        both("B7", "D1>F F-m1>G G-m2>R D1>G");
        both("B4", "F-m1>G G>R");
    }

    /** B19: the macro must not return too early, and must be able to return. */
    @Test
    void returning() {
        both("B7", "D1>F F-m1>G G-m2>R D1>R");
        both("B7", "F-m1>G G-m2>R F-n>R");
        both("B19", "F-m1>G G-m2>D1 D1>G");
    }

    /** B19: all returns are the same outcome, and links at returns change nothing. */
    @Test
    void severalReturns() {
        String spec = Models.spec(RULE, specMacro("XM", "A", "F", "F std:m1 R; F std:m2 Q")
                .replace("x:Q a a:GeneralAbstractState", "x:Q a s:GenericReturnToOriginReference"));
        for (String macro : new String[]{"F-m1>R1 F-m2>R2", "F-m1>R1 F-m2>R1"}) {
            String impl = LINK + calls("A", "M") + implMacro("M", macro);
            check("valid", spec, Models.impl(BEHAVIOR, impl));
            check("valid", spec, Models.impl(BEHAVIOR, impl + "y:R1 a:implements x:R ."));
        }
    }

    /** The link may stand at the subject that holds the macro. */
    @Test
    void linkAtTheMacroSubject() {
        String spec = outside(SPEC, "x:X", "x:P", "x:Q").replace("x:Q . x:Q", "x:Q . x:Q a a:StandAloneMacroSubject . x:Q");
        String impl = calls("A", "M") + "y:Q a a:StandAloneMacroSubject ; a:implements x:Q .\n";
        check("valid", spec, Models.impl(BEHAVIOR, impl + outside(implMacro("M", "F-m1>G G-m2>R"), "y:Y", "y:P", "y:Q")));
        check("M2", spec, Models.impl(BEHAVIOR, impl + outside(implMacro("M", "F-m1>R"), "y:Y", "y:P", "y:Q")));
    }

    /**
     * A specific macro (N) on a stand-alone macro subject (M). As Visio writes it, N also belongs to the subject that is
     * extended, but the link at each subject is only about its own macro.
     */
    @Test
    void specificMacroOnAStandAloneMacro() {
        String own = "%1$s:Q a a:StandAloneMacroSubject ; s:containsBehavior %1$s:%2$s, %1$s:%3$s . "
                + "%1$s:Q2 a a:MacroExtension ; a:extends %1$s:Q ; s:containsBehavior %1$s:%3$s .\n";
        String spec = outside(SPEC, "x:X", "x:P", "x:Q") + "x:X s:contains x:Q2 . x:XN a s:MacroBehavior .\n" + own.formatted("x", "XM", "XN");
        String impl = outside(implMacro("M", "F-m1>G G-m2>R"), "y:Y", "y:P", "y:Q") + "y:Y s:contains y:Q2 .\n"
                + outside(implMacro("N", "D8>R8"), "y:Y", "y:P", "y:Q2") + own.formatted("y", "M", "N");
        check("valid", spec, Models.impl(BEHAVIOR, impl + calls("A", "M") + "y:Q a:implements x:Q ."));
        check("B18", spec, Models.impl(BEHAVIOR, impl + calls("A", "N") + "y:Q a:implements x:Q ."));
        check("B18", spec, Models.impl(BEHAVIOR, impl + calls("A", "N") + "y:Q a:implements x:Q . y:Q2 a:implements x:Q2 ."));
    }

    /** A linked macro that calls itself, in both models. */
    @Test
    void recursion() {
        check("valid", SPEC + "x:F s:referencesMacroBehavior x:XM .",
                Models.impl(BEHAVIOR, LINK + calls("A", "M") + calls("F", "M") + implMacro("M", "F-m1>G G-m2>R")));
        check("B18", SPEC + "x:F s:referencesMacroBehavior x:XM .",
                Models.impl(BEHAVIOR, LINK + calls("A", "M") + implMacro("M", "F-m1>G G-m2>R")));
    }

    @Test
    void uncalledMacroOfTheSpecification() {
        VerificationReport report = Models.verify(Models.spec(RULE, specMacro("XM", "Z", "F", "F std:m1 R")), Models.impl(BEHAVIOR, ""));
        assertEquals("valid", broken(report), report.toString());
        assertEquals("B18", report.findings(Severity.NOTE).getFirst().rule());
    }
}
