package net.i2pm.alps.verification;

import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * The chart of "Revisiting the ALPS" (Fig. 10 and 11): which of six behaviors are valid for which rule. The label g
 * marks the transitions that lead from the group {A,B} to C.
 */
class PaperChartTest {

    private static final String[] BEHAVIORS = {
            "S>A A-t1,g>C C>A C>B B>E",
            "S>A A-t1>B A-t2,g>C C>E B>E",
            "S>A S>C A-t1>B C>B B>E",
            "S>A A-t1>B B-g>C B>E C>E",
            "S>A A-t1>B B>A B-g>C C>E",
            "S>A S>B A-t1,g>C B-g>C C>E"};

    @ParameterizedTest(name = "{0}")
    @CsvSource(delimiter = '|', textBlock = """
            A std:t1 B                    | v i i v v i
            A trigger:t1 B                | v i v v v i
            A prec:t1 B                   | v v i v v i
            B restrict:r A                | v v v v i v
            A final:t1 B                  | i i i v v i
            A advice:t1 B                 | v v v v v v
            A std:t1 B; A std:t2 C        | i v i i i i
            A trigger:t1 B; A trigger:t2 C| i v i i i i
            A prec:t1 B; A prec:t2 C      | i v i i i i
            A final:t1 B; A final:t2 C    | i v i i i i
            A std:t1 {B,C}                | v i i i v i
            A trigger:t1 {B,C}            | v i i i v i
            A prec:t1 {B,C}               | v i i v v i
            {A,B} std:g C                 | i i i i v i
            {A,B} trigger:g C             | i i i i v i
            {A,B} prec:g C                | i i i v v i
            """)
    void sameResultAsThePaper(String rule, String expected) {
        StringBuilder actual = new StringBuilder();
        StringBuilder reports = new StringBuilder();
        for (String behavior : BEHAVIORS) {
            VerificationReport report = Models.verify(Models.spec(rule, ""), Models.impl(behavior, ""));
            actual.append(actual.isEmpty() ? "" : " ").append(switch (report.result()) {
                case VALID -> "v";
                case NOT_VALID -> "i";
                case NOT_FULLY_CHECKED -> "?";
            });
            reports.append(behavior).append('\n').append(report);
        }
        assertEquals(expected, actual.toString(), reports.toString());
    }
}
