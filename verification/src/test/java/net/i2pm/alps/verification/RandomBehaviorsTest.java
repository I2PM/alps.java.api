package net.i2pm.alps.verification;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

import static org.junit.jupiter.api.Assertions.assertEquals;

/** Whatever X looks like: a copy of it is valid, also with additional states in between, and a copy without one transition is not. */
class RandomBehaviorsTest {

    private static final String[] NAMES = {"A", "B", "C", "F", "G", "H"};

    @Test
    @RandomModels
    void copiesAreValid() {
        Random random = new Random(20261228);
        for (int round = 0; round < 150; round++) {
            int size = 2 + random.nextInt(NAMES.length - 1);
            List<String> rules = new ArrayList<>();
            List<String> copy = new ArrayList<>(List.of("S>A"));
            List<String> inserted = new ArrayList<>(List.of("S>A"));
            for (int from = 0; from < size; from++) {
                // Every state but the last leads on to the next one; more transitions go anywhere, also back.
                for (int k = 0; k < (from == size - 1 ? 0 : 1 + random.nextInt(3)); k++) {
                    int to = k == 0 ? from + 1 : random.nextInt(size);
                    String t = "t" + rules.size();
                    rules.add(NAMES[from] + " std:" + t + " " + NAMES[to]);
                    copy.add(NAMES[from] + "-" + t + ">" + NAMES[to]);
                    boolean insert = random.nextBoolean();
                    inserted.add(NAMES[from] + "-" + t + ">" + (insert ? "D" + t + " D" + t + ">" : "") + NAMES[to]);
                }
            }
            String last = " " + NAMES[size - 1] + ">E";
            String spec = Models.spec(String.join(";", rules), "x:A a a:GeneralAbstractState , s:InitialStateOfBehavior .");
            expect("valid", spec, String.join(" ", copy) + last);
            expect("valid", spec, String.join(" ", inserted) + last);
            copy.remove(1 + random.nextInt(copy.size() - 1));
            VerificationReport report = Models.verify(spec, Models.impl(String.join(" ", copy) + last, ""));
            assertEquals(VerificationReport.Result.NOT_VALID, report.result(), rules + "\n" + copy);
        }
    }

    private static void expect(String expected, String spec, String behavior) {
        VerificationReport report = Models.verify(spec, Models.impl(behavior, ""));
        assertEquals(expected, report.result().text(), spec + "\n" + behavior + "\n" + report);
    }
}
