package net.i2pm.alps.sisi;

import net.i2pm.alps.api.PassDocument;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Compares the port with results of the Visio SiSi (VBA): Example5 from the SimpleSim examples. The Visio SiSi wrote
 * its results into the subject shapes of Example5.vsdx (in days); Example5.owl was exported from the same drawing.
 * The expected values below are those saved values, converted to hours.
 */
class VisioReferenceTest {

    static SimulationResult result;

    @BeforeAll
    static void simulate() throws Exception {
        PassDocument doc = PassDocument.load(Path.of(VisioReferenceTest.class.getResource("Example5.owl").toURI()));
        result = SiSi.run(doc.processModels().get(0));
    }

    static SubjectResult subject(String name) {
        return result.subjects().stream().filter(s -> s.name().equals(name)).findFirst().orElseThrow();
    }

    /** Visio stores its results in days, with 4 to 16 digits. */
    static void assertDays(double expectedDays, Duration actual, String what) {
        double hours = actual.toNanos() / 3_600_000_000_000d;
        assertEquals(expectedDays * 24, hours, 0.001, what);
    }

    @Test
    void subject1MatchesVisio() {
        SubjectResult s = subject("Subject 1");
        assertDays(0.445065625, s.activeDuration().mean(), "active mean");
        assertDays(0.4043115828564661, s.activeDuration().standardDeviation(), "active sd");
        assertDays(0.1139, s.activeDuration().min(), "active min");
        assertDays(1.624325, s.activeDuration().max(), "active max");
        assertDays(0.10695, s.waitingDuration().mean(), "waiting mean");
        assertDays(0.10695, s.waitingDuration().min(), "waiting min");
        assertDays(0.10695, s.waitingDuration().max(), "waiting max");
        assertDays(0, s.waitingDuration().standardDeviation(), "waiting sd");
        // Visio writes no "active known" flag for this subject: it waits for "Answer B", which is never sent
        assertFalse(s.activeDuration().known(), "active known");
        assertTrue(s.responsePathsKnown(), "responses known");
        assertTrue(s.firstSendPathsKnown(), "first sends known");
    }

    @Test
    void subject2MatchesVisio() {
        SubjectResult s = subject("Subject 2");
        assertDays(0.10695, s.activeDuration().mean(), "active mean");
        assertDays(0.10695, s.activeDuration().min(), "active min");
        assertDays(0.10695, s.activeDuration().max(), "active max");
        assertDays(0, s.activeDuration().standardDeviation(), "active sd");
        assertDays(0.1, s.waitingDuration().mean(), "waiting mean");
        assertDays(0.003475, s.waitingUntilActivation().mean(), "until activation mean");
        assertDays(0.003475, s.waitingUntilActivation().min(), "until activation min");
        assertDays(0.003475, s.waitingUntilActivation().max(), "until activation max");
        assertTrue(s.activeDuration().known(), "active known");
        assertTrue(s.responsePathsKnown(), "responses known");
        assertTrue(s.firstSendPathsKnown(), "first sends known");
    }

    @Test
    void theMissingAnswerIsReported() {
        assertTrue(result.findings(Finding.Severity.WARNING).stream()
                        .anyMatch(f -> f.message().contains("Answer B") && f.message().contains("could not get a response")),
                result.report());
    }
}
