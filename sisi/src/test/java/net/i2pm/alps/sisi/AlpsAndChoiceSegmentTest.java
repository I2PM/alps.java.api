package net.i2pm.alps.sisi;

import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Choice segments, extension behaviors and guards. */
class AlpsAndChoiceSegmentTest {

    static final String DAY_TIME = "http://www.w3.org/2001/XMLSchema#dayTimeDuration";
    static final String PASS = StandardPassIris.NS;
    static final double EPS = 1e-6;

    PassDocument doc;
    PassProcessModel model;
    ModelLayer layer;

    @BeforeEach
    void setUp() {
        doc = PassDocument.create("http://example.org/sisi-alps");
        model = doc.createProcessModel("Model");
        layer = model.createLayer("Layer", ModelLayer.Kind.BASE);
    }

    static State state(SubjectBehavior b, String id, State.Kind kind, Duration mean) {
        State st = b.createState(id, kind);
        if (mean != null) st.setValue(SimpleSimData.DURATION_MEAN, mean.toString(), DAY_TIME);
        return st;
    }

    /** {@code container contains part} (the typed API creates states only in behaviors). */
    void contains(State container, State part) {
        container.addRelated(PASS + "contains", part);
    }

    void initialInner(State path, State initial) {
        path.addRelated(PASS + "hasInitialState", initial);
    }

    static double hours(Duration d) {
        return d.toNanos() / 3_600_000_000_000d;
    }

    /** A (1 h), then a choice segment whose two paths take 2 h and 3 h, then the end. */
    State choiceSegmentModel() {
        Subject clerk = layer.createSubject("Clerk");
        SubjectBehavior b = clerk.createBaseBehavior("SBD");
        State a = state(b, "A", State.Kind.DO, Duration.ofHours(1));
        State segment = state(b, "Segment", State.Kind.CHOICE_SEGMENT, null);
        State path1 = state(b, "Path1", State.Kind.CHOICE_SEGMENT_PATH, null);
        State path2 = state(b, "Path2", State.Kind.CHOICE_SEGMENT_PATH, null);
        State p1 = state(b, "P1", State.Kind.DO, Duration.ofHours(2));
        State p2 = state(b, "P2", State.Kind.DO, Duration.ofHours(3));
        State end = state(b, "End", State.Kind.DO, null);
        end.setEndState(true);
        contains(segment, path1);
        contains(segment, path2);
        contains(path1, p1);
        contains(path2, p2);
        initialInner(path1, p1);
        initialInner(path2, p2);
        b.createTransition("ToSegment", a, segment);
        b.createTransition("P1Done", p1, path1);        // the end of a path: a transition to the path itself
        b.createTransition("P2Done", p2, path2);
        b.createTransition("AfterSegment", segment, end);
        return path2;
    }

    @Test
    void choiceSegmentPathsRunOneAfterTheOther() {
        choiceSegmentModel();
        SimulationResult result = SiSi.run(model);
        SubjectResult r = result.subject("Clerk").orElseThrow();
        assertEquals(1 + 2 + 3, hours(r.activeDuration().mean()), EPS, result::report);
        assertEquals(1, r.endStateChances().get("End"), EPS, result::report);
        assertTrue(result.findings(Finding.Severity.ERROR).isEmpty(), result::report);
    }

    @Test
    void anOptionalPathDoesNotCountForTheMinimum() {
        State path2 = choiceSegmentModel();
        path2.setValue(StandardPassIris.OPTIONAL_TO_START, "true", "http://www.w3.org/2001/XMLSchema#boolean");
        SubjectResult r = SiSi.run(model).subject("Clerk").orElseThrow();
        assertEquals(6, hours(r.activeDuration().mean()), EPS);
        assertEquals(3, hours(r.activeDuration().min()), EPS, "path 2 (3 h) may be skipped");
    }

    @Test
    void anExtensionAnswersForItsBaseSubject() {
        Subject customer = layer.createSubject("Customer");
        Subject service = layer.createSubject("Service");
        MessageSpecification request = layer.createMessageSpecification("Request");
        MessageSpecification info = layer.createMessageSpecification("Info");

        SubjectBehavior c = customer.createBaseBehavior("SBD_Customer");
        State send = state(c, "SendRequest", State.Kind.SEND, null);
        State wait = state(c, "WaitForInfo", State.Kind.RECEIVE, null);
        State done = state(c, "Done", State.Kind.DO, null);
        done.setEndState(true);
        c.createTransition("Sent", send, wait).setMessage(service, request);
        c.createTransition("GotInfo", wait, done).setMessage(service, info);

        SubjectBehavior s = service.createBaseBehavior("SBD_Service");
        State receive = state(s, "ReceiveRequest", State.Kind.RECEIVE, null);
        State process = state(s, "Process", State.Kind.DO, Duration.ofHours(1));
        process.setEndState(true);
        s.createTransition("GotRequest", receive, process).setMessage(customer, request);

        // the extension adds: after Process, send Info to the customer (2 h)
        Subject extension = layer.createSubject("ServiceExtension", Subject.Kind.EXTENSION);
        extension.setExtendedSubject(service);
        SubjectBehavior e = extension.createBehavior("SBD_Extension", SubjectBehavior.Kind.EXTENSION);
        State atProcess = state(e, "AtProcess", State.Kind.REFERENCE, null);
        atProcess.setInitialState(false);
        State sendInfo = state(e, "SendInfo", State.Kind.SEND, Duration.ofHours(2));
        State back = state(e, "BackToProcess", State.Kind.REFERENCE, null);
        e.createTransition("Extend", atProcess, sendInfo);
        e.createTransition("InfoSent", sendInfo, back).setMessage(customer, info);

        SimulationResult result = SiSi.run(model);
        SubjectResult cust = result.subject("Customer").orElseThrow();
        assertTrue(cust.activeDuration().known(), result::report);
        assertEquals(2, hours(cust.activeDuration().mean()), EPS, "the extension's first send of Info takes 2 h");
        assertTrue(result.findings().stream().anyMatch(f -> f.message().contains("is an extension behavior")),
                result::report);
        assertTrue(result.subject("ServiceExtension").orElseThrow().simulated(), "entered at its state reference");
    }

    @Test
    void guardBehaviorsAreNotedAndWarnedAbout() {
        Subject service = layer.createSubject("Service");
        SubjectBehavior s = service.createBaseBehavior("SBD_Service");
        state(s, "Work", State.Kind.DO, Duration.ofHours(1)).setEndState(true);
        Subject guard = layer.createSubject("Interrupt", Subject.Kind.GUARD_EXTENSION);
        guard.setExtendedSubject(service);
        SubjectBehavior g = guard.createBehavior("SBD_Guard", SubjectBehavior.Kind.GUARD);
        state(g, "Handle", State.Kind.DO, Duration.ofMinutes(10)).setEndState(true);

        SimulationResult result = SiSi.run(model);
        assertTrue(result.findings().stream().anyMatch(f -> f.message().contains("Interrupt is a guard behavior")), result::report);
        assertTrue(result.findings().stream().anyMatch(f -> f.message().startsWith("Warning: the model contains guard behaviors")));
        assertEquals(1, hours(result.subject("Service").orElseThrow().activeDuration().mean()), EPS,
                "guards are not part of the guarded subject's runtime");
    }

    /** Standard PASS has no guard extensions: the guard belongs to the subject itself. */
    @Test
    void guardsOfTheSubjectItselfAreWarnedAboutToo() {
        Subject service = layer.createSubject("Service");
        state(service.createBaseBehavior("SBD_Service"), "Work", State.Kind.DO, Duration.ofHours(1)).setEndState(true);
        state(service.createBehavior("SBD_Guard", SubjectBehavior.Kind.GUARD), "Handle", State.Kind.DO,
                Duration.ofMinutes(10)).setEndState(true);

        SimulationResult result = SiSi.run(model);
        assertTrue(result.findings().stream().anyMatch(f -> f.message().contains("SBD_Guard is a guard behavior of Service")), result::report);
        assertTrue(result.findings().stream().anyMatch(f -> f.message().startsWith("Warning: the model contains guard behaviors")));
        assertEquals(1, hours(result.subject("Service").orElseThrow().activeDuration().mean()), EPS);
    }

    /** What an extension or a guard sends counts for the subject, whether its name sorts before the subject or after it. */
    @Test
    void messagesOfExtensionsAndGuardsCountForTheSubject() {
        for (String name : new String[] {"A_Extension", "Z_Extension", "Service"}) {
            setUp();
            Subject customer = layer.createSubject("Customer", Subject.Kind.INTERFACE);
            Subject service = layer.createSubject("Service");
            state(service.createBaseBehavior("SBD_Service"), "Work", State.Kind.DO, null).setEndState(true);
            Subject sender = service;
            if (!name.equals("Service")) {
                sender = layer.createSubject(name, Subject.Kind.EXTENSION);
                sender.setExtendedSubject(service);
            }
            SubjectBehavior b = sender.createBehavior("SBD_More", SubjectBehavior.Kind.GUARD);
            State send = state(b, "Send", State.Kind.SEND, null);
            State end = state(b, "End", State.Kind.DO, null);
            end.setEndState(true);
            b.createTransition("T", send, end).setMessage(customer, layer.createMessageSpecification("Refund"));
            layer.createMessageExchange("X", service, customer, layer.createMessageSpecification("Never"));
            if (sender != service) {
                layer.createMessageExchange("Y", service, customer, doc.elementById("Refund").orElseThrow()
                        .as(net.i2pm.alps.api.MessageSpecification.class).orElseThrow());
            }

            SimulationResult result = SiSi.run(model);
            assertTrue(result.findings().stream().noneMatch(f -> f.message().contains("> Refund <")), result::report);
            assertTrue(result.findings().stream().anyMatch(f -> f.subject().equals("Service")
                    && f.message().contains("> Never < is defined to be send in the SID but never send")), result::report);
        }
    }
}
