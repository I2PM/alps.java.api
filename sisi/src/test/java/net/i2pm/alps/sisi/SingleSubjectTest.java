package net.i2pm.alps.sisi;

import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Times and chances inside one subject, on models whose results can be worked out by hand. */
class SingleSubjectTest {

    static final String DAY_TIME = "http://www.w3.org/2001/XMLSchema#dayTimeDuration";
    static final String DOUBLE = "http://www.w3.org/2001/XMLSchema#double";
    static final double EPS = 1e-6;

    PassDocument doc;
    PassProcessModel model;
    ModelLayer layer;
    Subject clerk;
    SubjectBehavior sbd;

    @BeforeEach
    void setUp() {
        doc = PassDocument.create("http://example.org/sisi-test");
        model = doc.createProcessModel("Model");
        layer = model.createLayer("Layer", ModelLayer.Kind.BASE);
        clerk = layer.createSubject("Clerk");
        sbd = clerk.createBaseBehavior("SBD_Clerk");
    }

    State doState(String id, Duration mean) {
        State s = sbd.createState(id, State.Kind.DO);
        if (mean != null) s.setValue(SimpleSimData.DURATION_MEAN, mean.toString(), DAY_TIME);
        return s;
    }

    static void chance(Transition t, double chance) {
        t.setValue(SimpleSimData.CHOICE_CHANCE, Double.toString(chance), DOUBLE);
    }

    SubjectResult clerkResult(SimulationResult r) {
        return r.subject("Clerk").orElseThrow();
    }

    static double hours(Duration d) {
        return d.toNanos() / 3_600_000_000_000d;
    }

    @Test
    void aSequenceAddsUp() {
        State a = doState("A", Duration.ofHours(1));
        State b = doState("B", Duration.ofHours(2));
        b.setEndState(true);
        sbd.createTransition("AB", a, b);
        SubjectResult r = clerkResult(SiSi.run(model));
        assertTrue(r.simulated());
        assertEquals(3, hours(r.activeDuration().mean()), EPS);
        assertEquals(3, hours(r.activeDuration().min()), EPS);
        assertEquals(3, hours(r.activeDuration().max()), EPS);
        assertTrue(r.activeDuration().known());
        assertEquals(1, r.endStateChances().get("B"), EPS);
    }

    @Test
    void choicesAreWeightedByTheirChances() {
        State a = doState("A", Duration.ofHours(1));
        State b = doState("B", Duration.ofHours(2));
        State c = doState("C", Duration.ofHours(4));
        b.setEndState(true);
        c.setEndState(true);
        chance(sbd.createTransition("AB", a, b), 0.25);
        chance(sbd.createTransition("AC", a, c), 0.75);

        SimulationResult result = SiSi.run(model);
        SubjectResult r = clerkResult(result);
        assertEquals(1 + 0.25 * 2 + 0.75 * 4, hours(r.activeDuration().mean()), EPS);
        assertEquals(3, hours(r.activeDuration().min()), EPS, "absolute min: the shortest path");
        assertEquals(5, hours(r.activeDuration().max()), EPS, "absolute max: the longest path");
        // standard deviation of the mixture: sqrt(0.25*2^2 + 0.75*4^2 - 3.5^2)
        assertEquals(Math.sqrt(0.25 * 4 + 0.75 * 16 - 3.5 * 3.5), hours(r.activeDuration().standardDeviation()), 1e-4);
        assertEquals(0.25, r.endStateChances().get("B"), EPS);
        assertEquals(0.75, r.endStateChances().get("C"), EPS);

        // weighted min/max instead of absolute ones
        SubjectResult weighted = clerkResult(SiSi.run(model, SiSiSettings.defaults().withAbsoluteMinMax(false)));
        assertEquals(1 + 0.25 * 2 + 0.75 * 4, hours(weighted.activeDuration().min()), EPS);
    }

    @Test
    void loopsAreCutOffAtTheRecursionDepth() {
        State work = doState("Work", Duration.ofHours(1));
        State done = doState("Done", null);
        done.setEndState(true);
        chance(sbd.createTransition("Again", work, work), 0.5);
        chance(sbd.createTransition("Finish", work, done), 0.5);

        SimulationResult result = SiSi.run(model);
        SubjectResult r = clerkResult(result);
        // Work occurs up to 3 times on a path: done after 1, 2 or 3 rounds; the 4th visit is cut off
        assertEquals(0.5 + 0.25 + 0.125, r.endStateChances().get("Done"), EPS);
        assertEquals(0.875, r.sumOfEndStateChances(), EPS);
        assertTrue(result.findings().stream().anyMatch(f -> f.message().startsWith("Note: Sum of chances")),
                result::report);

        SubjectResult deeper = clerkResult(SiSi.run(model, SiSiSettings.defaults().withMaxRecursionDepth(6)));
        assertTrue(deeper.sumOfEndStateChances() > 0.98);
    }

    @Test
    void aTimeoutTakesTheChanceOfTheStateTakingLonger() {
        State a = sbd.createState("A", State.Kind.DO);
        a.setValue(SimpleSimData.DURATION_MEAN, "PT1H", DAY_TIME);
        a.setValue(SimpleSimData.DURATION_DEVIATION, "PT30M", DAY_TIME);
        State ok = doState("Ok", null);
        State late = doState("Late", null);
        ok.setEndState(true);
        late.setEndState(true);
        sbd.createTransition("Done", a, ok);
        sbd.createTransition("TooLong", a, late, Transition.Kind.TIME).setTimeout(Duration.ofHours(2));

        SubjectResult r = clerkResult(SiSi.run(model));
        double tail = PathTree.normalUpperTailChance(2);  // the timeout is 2 sigmas above the mean
        assertEquals(0.02275, tail, 1e-4);
        assertEquals(tail, r.endStateChances().get("Late"), 1e-6);
        assertEquals(1 - tail, r.endStateChances().get("Ok"), 1e-6);
    }

    @Test
    void onlyAMaximumMeansAUniformDuration() {
        State a = sbd.createState("A", State.Kind.DO);
        a.setValue(SimpleSimData.DURATION_MAX, "PT4H", DAY_TIME);
        a.setEndState(true);
        SubjectResult r = clerkResult(SiSi.run(model));
        assertEquals(2, hours(r.activeDuration().mean()), EPS);
        assertEquals(4 / Math.sqrt(12), hours(r.activeDuration().standardDeviation()), 1e-4);
        assertEquals(0, hours(r.activeDuration().min()), EPS);
        assertEquals(4, hours(r.activeDuration().max()), EPS);
    }

    @Test
    void messagesFromSubjectsWithoutBehaviorShareTheChance() {
        Subject a = layer.createSubject("A");
        Subject b = layer.createSubject("B");
        MessageSpecification m1 = layer.createMessageSpecification("M1");
        MessageSpecification m2 = layer.createMessageSpecification("M2");
        State wait = sbd.createState("Wait", State.Kind.DO);
        State receive = sbd.createState("Receive", State.Kind.RECEIVE);
        State x = doState("X", Duration.ofHours(1));
        State y = doState("Y", Duration.ofHours(3));
        x.setEndState(true);
        y.setEndState(true);
        sbd.createTransition("ToReceive", wait, receive);
        sbd.createTransition("GotM1", receive, x).setMessage(a, m1);
        sbd.createTransition("GotM2", receive, y).setMessage(b, m2);

        SubjectResult r = clerkResult(SiSi.run(model));
        assertEquals(0.5, r.endStateChances().get("X"), EPS);
        assertEquals(0.5, r.endStateChances().get("Y"), EPS);
        assertEquals(2, hours(r.activeDuration().mean()), EPS);
        assertFalse(r.activeDuration().known(), "A and B have no behavior: their messages' times are unknown");
    }

    @Test
    void costsAndBilledTime() {
        State a = doState("A", Duration.ofHours(2));
        a.setValue(SimpleSimData.COST_PER_EXECUTION, "50", DOUBLE);
        State b = doState("B", Duration.ofHours(1));
        b.setValue(SimpleSimData.COST_PER_EXECUTION, "10", DOUBLE);
        b.setEndState(true);
        sbd.createTransition("AB", a, b);
        SubjectResult r = clerkResult(SiSi.run(model));
        assertEquals(60, r.costs().mean(), EPS);
        assertEquals(3, hours(r.billedDuration().mean()), EPS, "do states are billed");
    }

    @Test
    void theModelCheckReportsBrokenBehaviors() {
        State send = sbd.createState("Send", State.Kind.SEND);       // a send state without a send transition
        State x = doState("X", null);
        State unreachable = doState("Unreachable", null);
        x.setEndState(true);
        unreachable.setEndState(true);
        sbd.createTransition("Wrong", send, x, Transition.Kind.DO);   // a do transition from a send state

        SimulationResult result = SiSi.run(model);
        String report = result.report();
        assertTrue(has(result, "send states must have at least one out-going send transition"), report);
        assertTrue(has(result, "has invalid outgoing Transition: Wrong"), report);
        assertTrue(has(result, "shape: Unreachable not in a valid path"), report);
    }

    @Test
    void aBehaviorWithoutStartStateIsReported() {
        // A subject with a behavior but no states
        SimulationResult result = SiSi.run(model);
        assertTrue(has(result, "No Start State found in SBD of: Clerk"), result::report);
        assertFalse(clerkResult(result).simulated());
    }

    @Test
    void tooManyPathsAreReportedInsteadOfUsingUpTheMemory() {
        State previous = doState("S0", null);
        for (int i = 1; i <= 40; i++) {
            State next = doState("S" + i, null);
            sbd.createTransition("T" + i + "a", previous, next);
            sbd.createTransition("T" + i + "b", previous, next);
            previous = next;
        }
        previous.setEndState(true);

        SimulationResult result = SiSi.run(model);
        assertFalse(clerkResult(result).simulated());
        assertTrue(result.findings().stream().anyMatch(f -> f.severity() == Finding.Severity.ERROR
                && f.message().startsWith("The behavior of Clerk is not simulated: the paths of the model have more than")),
                result::report);
        assertTrue(result.findings().stream().noneMatch(f -> f.message().contains("not in a valid path")), result::report);
    }

    @Test
    void theLimitOfPathStepsCanBeChanged() {
        State a = doState("A", null);
        State b = doState("B", null);
        State c = doState("C", null);
        sbd.createTransition("AB", a, b);
        sbd.createTransition("BC", b, c);
        c.setEndState(true);
        assertFalse(clerkResult(SiSi.run(model, SiSiSettings.defaults().withMaxPathSteps(2))).simulated());
        assertTrue(clerkResult(SiSi.run(model, SiSiSettings.defaults().withMaxPathSteps(3))).simulated());
    }

    @Test
    void durationsAreReadLeniently() {
        assertEquals(5.0 / (24 * 60) + 2.4 / (24 * 3600), SimpleSimData.parseDays("PT5M2,4S").orElseThrow(), 1e-12);
        assertEquals(1.5, SimpleSimData.parseDays("P1DT12H").orElseThrow(), 1e-12);
        assertEquals(0, SimpleSimData.parseDays("P0DT0H0M0S").orElseThrow(), 1e-12);
        assertTrue(SimpleSimData.parseDays("P1DT").isEmpty());
        assertTrue(SimpleSimData.parseDays("five minutes").isEmpty());
    }

    static boolean has(SimulationResult r, String text) {
        return r.findings().stream().anyMatch(f -> f.message().contains(text));
    }
}
