package net.i2pm.alps.snapshot;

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
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Snapshots copy a model into plain objects that a runtime can walk, and do not follow later changes. */
class SnapshotTest {

    static final String SIMPLE_SIM_MEAN = "http://www.imi.kit.edu/abstract-pass-ont#hasSimpleSimDurationMeanValue";

    PassDocument doc;
    PassProcessModel model;

    /**
     * Customer sends an order, then waits for the invoice (or gives up after 30 minutes). Shop receives the order,
     * checks it and sends the invoice.
     */
    @BeforeEach
    void build() {
        doc = PassDocument.create("http://example.org/alps-test/snapshot");
        model = doc.createProcessModel("OrderProcess");
        ModelLayer layer = model.createLayer("BaseLayer", ModelLayer.Kind.BASE);
        Subject customer = layer.createSubject("Customer");
        Subject shop = layer.createSubject("Shop");
        customer.setStartSubject(true);
        MessageSpecification order = layer.createMessageSpecification("Order");
        MessageSpecification invoice = layer.createMessageSpecification("Invoice");

        SubjectBehavior c = customer.createBaseBehavior("SBD_Customer");
        State sendOrder = c.createState("SendOrder", State.Kind.SEND);
        State waitInvoice = c.createState("WaitForInvoice", State.Kind.RECEIVE);
        State paid = c.createState("Paid", State.Kind.DO);
        State gaveUp = c.createState("GaveUp", State.Kind.DO);
        paid.setEndState(true);
        gaveUp.setEndState(true);
        c.createTransition("OrderSent", sendOrder, waitInvoice).setMessage(shop, order);
        c.createTransition("InvoiceReceived", waitInvoice, paid).setMessage(shop, invoice);
        c.createTransition("TooLong", waitInvoice, gaveUp, Transition.Kind.TIME).setTimeout(Duration.ofMinutes(30));

        SubjectBehavior s = shop.createBaseBehavior("SBD_Shop");
        State receiveOrder = s.createState("ReceiveOrder", State.Kind.RECEIVE);
        State check = s.createState("CheckOrder", State.Kind.DO);
        State sendInvoice = s.createState("SendInvoice", State.Kind.SEND);
        State done = s.createState("Done", State.Kind.DO);
        done.setEndState(true);
        check.setValue(SIMPLE_SIM_MEAN, "PT5M", "http://www.w3.org/2001/XMLSchema#dayTimeDuration");
        s.createTransition("OrderReceived", receiveOrder, check).setMessage(customer, order);
        s.createTransition("Checked", check, sendInvoice);
        s.createTransition("InvoiceSent", sendInvoice, done).setMessage(customer, invoice);
    }

    @Test
    void copiesTheModel() {
        ProcessSnapshot snap = model.snapshot();
        assertEquals(2, snap.subjects().size());
        assertEquals(List.of("Customer"), snap.startSubjects().stream().map(ElementSnapshot::name).toList());
        assertEquals(2, snap.messageSpecifications().size());

        SubjectSnapshot customer = snap.subject("Customer").orElseThrow();
        SubjectBehaviorSnapshot sbd = customer.baseBehavior().orElseThrow();
        assertEquals(customer, sbd.subject().orElseThrow());
        assertEquals("SendOrder", sbd.initialState().orElseThrow().name());
        assertEquals(2, sbd.endStates().size());

        StateSnapshot waiting = sbd.state("WaitForInvoice").orElseThrow();
        assertTrue(waiting.isReceive());
        assertEquals(List.of("InvoiceReceived", "TooLong"),
                waiting.outgoingTransitions().stream().map(ElementSnapshot::name).toList(), "sorted by IRI");

        TransitionSnapshot received = waiting.outgoingTransitions().get(0);
        assertEquals("Invoice", received.messageType().orElseThrow().name());
        assertEquals("Shop", received.partner().orElseThrow().name());
        assertEquals("Paid", received.target().orElseThrow().name());
        assertEquals(waiting, received.source().orElseThrow());
        assertTrue(received.messageExchange().isPresent(), "setMessage links the exchange");

        TransitionSnapshot tooLong = waiting.outgoingTransitions().get(1);
        assertEquals(Optional.of(Duration.ofMinutes(30)), tooLong.timeoutDuration());

        StateSnapshot check = snap.subject("Shop").orElseThrow().baseBehavior().orElseThrow()
                .state("CheckOrder").orElseThrow();
        assertEquals(Optional.of("PT5M"), check.value(SIMPLE_SIM_MEAN), "literal values are copied");

        MessageExchangeSnapshot exchange = received.messageExchange().get();
        assertEquals("Shop", exchange.sender().orElseThrow().name());
        assertEquals(List.of(exchange), customer.incomingMessageExchanges().stream()
                .filter(x -> x.messageType().orElseThrow().name().equals("Invoice")).toList());
        assertEquals(snap.element(received.iri()), Optional.of(received));
    }

    @Test
    void findsMatchingSendsAndReceives() {
        ProcessSnapshot snap = model.snapshot();
        TransitionSnapshot orderSent = snap.element(iriOf("OrderSent"), TransitionSnapshot.class).orElseThrow();
        List<TransitionSnapshot> receives = snap.matchingReceives(orderSent);
        assertEquals(List.of("OrderReceived"), receives.stream().map(ElementSnapshot::name).toList());
        assertEquals(List.of(orderSent), snap.matchingSends(receives.get(0)));
    }

    @Test
    void doesNotFollowLaterChanges() {
        ProcessSnapshot snap = model.snapshot();
        Subject customer = (Subject) doc.elementById("Customer").orElseThrow();
        customer.delete();
        customer = null;
        assertEquals(2, snap.subjects().size(), "the snapshot keeps its copy");
        assertEquals(1, model.snapshot().subjects().size(), "a new snapshot sees the change");
        assertThrows(UnsupportedOperationException.class, () -> snap.subjects().clear());
        assertThrows(UnsupportedOperationException.class,
                () -> snap.subjects().get(0).behaviors().clear());
    }

    @Test
    void sameModelGivesTheSameOrder() {
        List<String> first = allNames(model.snapshot());
        List<String> second = allNames(model.snapshot());
        assertEquals(first, second);
    }

    @Test
    void aSnapshotIsEnoughToRunTheProcess() throws Exception {
        ProcessSnapshot snap = model.snapshot();
        // Run it on another thread, to use the snapshot as a runtime would: built once, shared read-only
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            Future<List<String>> run = executor.submit(() -> new MiniEngine(snap).run());
            assertEquals(List.of(
                    "Customer: SendOrder -OrderSent-> WaitForInvoice",
                    "Shop: ReceiveOrder -OrderReceived-> CheckOrder",
                    "Shop: CheckOrder -Checked-> SendInvoice",
                    "Shop: SendInvoice -InvoiceSent-> Done",
                    "Customer: WaitForInvoice -InvoiceReceived-> Paid"), run.get());
        } finally {
            executor.shutdown();
        }
    }

    private String iriOf(String id) {
        return doc.elementById(id).orElseThrow().iri();
    }

    private static List<String> allNames(ProcessSnapshot snap) {
        List<String> names = new ArrayList<>();
        for (SubjectSnapshot s : snap.subjects()) {
            names.add(s.name());
            for (SubjectBehaviorSnapshot b : s.behaviors()) {
                b.states().forEach(st -> names.add(st.name()));
                b.transitions().forEach(t -> names.add(t.name()));
            }
        }
        return names;
    }

    /**
     * A deliberately small interpreter: one instance per subject, input pools as queues, do transitions taken at
     * once, receives taken when a matching message waits, time transitions only when nothing else can happen.
     */
    static final class MiniEngine {
        private final ProcessSnapshot snap;
        private final Map<SubjectSnapshot, StateSnapshot> current = new HashMap<>();
        private final Map<SubjectSnapshot, Deque<Delivered>> inputPools = new HashMap<>();
        private final List<String> trace = new ArrayList<>();

        record Delivered(SubjectSnapshot from, MessageSpecificationSnapshot message) { }

        MiniEngine(ProcessSnapshot snap) {
            this.snap = snap;
            for (SubjectSnapshot s : snap.subjects()) {
                s.baseBehavior().flatMap(SubjectBehaviorSnapshot::initialState).ifPresent(st -> current.put(s, st));
                inputPools.put(s, new ArrayDeque<>());
            }
        }

        List<String> run() {
            for (int step = 0; step < 100; step++) {
                if (!stepOnce(false) && !stepOnce(true)) break;
            }
            return trace;
        }

        private boolean stepOnce(boolean allowTimeouts) {
            for (SubjectSnapshot s : snap.subjects()) {
                StateSnapshot state = current.get(s);
                if (state == null || state.isEndState()) continue;
                for (TransitionSnapshot t : state.outgoingTransitions()) {
                    if (enabled(s, t, allowTimeouts)) {
                        fire(s, t);
                        return true;
                    }
                }
            }
            return false;
        }

        private boolean enabled(SubjectSnapshot s, TransitionSnapshot t, boolean allowTimeouts) {
            return switch (t.kind()) {
                case DO, SEND -> true;
                case RECEIVE -> inputPools.get(s).stream().anyMatch(d -> matches(t, d));
                case TIME -> allowTimeouts;
                default -> false;
            };
        }

        private static boolean matches(TransitionSnapshot receive, Delivered d) {
            return receive.messageType().equals(Optional.of(d.message()))
                    && receive.partner().map(p -> p.equals(d.from())).orElse(true);
        }

        private void fire(SubjectSnapshot s, TransitionSnapshot t) {
            if (t.isSend()) inputPools.get(t.partner().orElseThrow()).add(new Delivered(s, t.messageType().orElseThrow()));
            if (t.isReceive()) inputPools.get(s).removeIf(new java.util.function.Predicate<>() {
                boolean done;
                public boolean test(Delivered d) {
                    if (done || !matches(t, d)) return false;
                    return done = true;
                }
            });
            StateSnapshot target = t.target().orElseThrow();
            trace.add(s.name() + ": " + current.get(s).name() + " -" + t.name() + "-> " + target.name());
            current.put(s, target);
        }
    }

    @Test
    void anEmptyModelGivesAnEmptySnapshot() {
        ProcessSnapshot empty = doc.createProcessModel("Empty").snapshot();
        assertTrue(empty.subjects().isEmpty());
        assertFalse(empty.toString().isEmpty());
    }

    /** Tools list the behavior of an extension in the extended subject too, for tools that only know standard PASS. */
    @Test
    void behaviorsListedTwiceBelongToTheExtension() {
        for (String name : List.of("A_Guard", "Z_Guard")) {   // sorted before and after the shop
            build();
            Subject shop = doc.elementById("Shop").flatMap(e -> e.as(Subject.class)).orElseThrow();
            Subject customer = doc.elementById("Customer").flatMap(e -> e.as(Subject.class)).orElseThrow();
            MessageSpecification order = doc.elementById("Order").flatMap(e -> e.as(MessageSpecification.class)).orElseThrow();
            Subject guard = model.createSubject(name, Subject.Kind.GUARD_EXTENSION);
            guard.setExtendedSubject(shop);
            SubjectBehavior b = guard.createBehavior("SBD_Guard", SubjectBehavior.Kind.GUARD);
            shop.addRelated("http://www.i2pm.net/standard-pass-ont#containsBehavior", b);
            assertEquals(Optional.of(guard), b.subject());
            assertTrue(shop.behaviors().contains(b));

            State wait = b.createState("GuardWait", State.Kind.RECEIVE);
            Transition again = b.createTransition("GuardReceive", wait, b.createState("GuardEnd", State.Kind.DO));
            int exchanges = model.messageExchanges().size();
            again.setMessage(customer, order);
            assertEquals(exchanges, model.messageExchanges().size(), "the exchange with the shop serves the guard too");

            ProcessSnapshot snapshot = model.snapshot();
            TransitionSnapshot receive = snapshot.subject("Shop").orElseThrow().behaviors().stream()
                    .flatMap(x -> x.transitions().stream()).filter(x -> x.id().equals(Optional.of("GuardReceive")))
                    .findFirst().orElseThrow();
            assertEquals(1, snapshot.matchingSends(receive).size());
            assertEquals(2, snapshot.matchingReceives(snapshot.matchingSends(receive).get(0)).size());
            assertTrue(doc.validate().issues().stream().noneMatch(i -> i.rule().contains("without-")
                    && i.toString().contains("GuardReceive")), () -> doc.validate().toString());
        }
    }
}
