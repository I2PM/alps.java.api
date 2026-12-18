package net.i2pm.alps.api;

import net.i2pm.alps.vocab.StandardPass;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Builds a model through the API, then edits, saves, reloads and deletes parts of it. */
class EditingTest {

    static final String BASE = "http://example.org/alps-test/editing";

    @TempDir
    Path tempDir;

    PassDocument doc;
    PassProcessModel model;
    ModelLayer layer;
    Subject customer;
    Subject shop;
    MessageSpecification order;
    SubjectBehavior customerSbd;
    State sendOrder;
    State done;
    Transition sent;

    /** Customer sends an order to the shop, then is done. */
    @BeforeEach
    void build() {
        doc = PassDocument.create(BASE);
        model = doc.createProcessModel("OrderProcess");
        layer = model.createLayer("BaseLayer", ModelLayer.Kind.BASE);
        customer = layer.createSubject("Customer");
        shop = layer.createSubject("Shop");
        customer.setStartSubject(true);
        order = layer.createMessageSpecification("Order");
        customerSbd = customer.createBaseBehavior("SBD_Customer");
        sendOrder = customerSbd.createState("SendOrder", State.Kind.SEND);
        done = customerSbd.createState("Done", State.Kind.DO);
        done.setEndState(true);
        sent = customerSbd.createTransition("Sent", sendOrder, done);
        sent.setMessage(shop, order);
    }

    @Test
    void createdStructureReadsBack() {
        assertEquals(ModelLayer.Kind.BASE, layer.kind());
        assertEquals(List.of(customer, shop), layer.subjects(), "sorted by IRI");
        // Created in the layer, and listed in the model too, as PASS tools write it
        assertTrue(model.contents().containsAll(List.of(layer, customer, shop, order, customerSbd)));
        assertEquals(List.of(customer), model.startSubjects());
        assertEquals(SubjectBehavior.Kind.BASE, customerSbd.kind());
        assertEquals(customerSbd, customer.baseBehavior().orElseThrow());
        assertEquals(customer, customerSbd.subject().orElseThrow());
        assertEquals(sendOrder, customerSbd.initialState().orElseThrow(), "first state becomes initial");
        assertEquals(List.of(done), customerSbd.endStates());
        assertEquals(Transition.Kind.SEND, sent.kind(), "kind follows the source state");
        assertEquals(sendOrder, sent.source().orElseThrow());
        assertEquals(done, sent.target().orElseThrow());
        assertEquals(List.of(sent), sendOrder.outgoingTransitions());
    }

    @Test
    void newLayersAndBehaviorsGetPriorities() {
        // As the PASS tools write it: layers numbered in creation order, behaviors 1
        assertEquals(1, layer.priority().orElseThrow());
        ModelLayer second = model.createLayer("Extension", ModelLayer.Kind.EXTENSION);
        assertEquals(2, second.priority().orElseThrow());
        layer.setPriority(7);
        assertEquals(8, model.createLayer("Third").priority().orElseThrow());
        assertEquals(1, customerSbd.priority().orElseThrow());
        customerSbd.setPriority(3);
        assertEquals(3, customerSbd.priority().orElseThrow());
        sent.setPriority(2);
        assertEquals(2, sent.priority().orElseThrow());
        assertTrue(doc.validate().ofRule("behavior-priority").isEmpty());
        assertTrue(doc.validate().ofRule("layer-priority").isEmpty());
    }

    @Test
    void elementByIdWithKind() {
        assertEquals(customer, doc.elementById("Customer", Subject.class).orElseThrow());
        assertEquals(customerSbd, doc.elementById("SBD_Customer", SubjectBehavior.class).orElseThrow());
        assertTrue(doc.elementById("Customer", State.class).isEmpty(), "not of that kind");
        assertTrue(doc.elementById("Nobody", Subject.class).isEmpty());
        // Several elements with one ID: of those of the kind, the one with the smallest IRI
        State dup = customerSbd.createState("Dup", State.Kind.DO);
        dup.setId("Customer");
        assertEquals(customer, doc.elementById("Customer", Subject.class).orElseThrow());
        assertEquals(dup, doc.elementById("Customer", State.class).orElseThrow());
    }

    @Test
    void setMessageCreatesTheMatchingExchange() {
        TransitionCondition condition = sent.condition().orElseThrow();
        assertEquals(TransitionCondition.Kind.SEND, condition.kind());
        assertEquals(order, sent.messageType().orElseThrow());
        assertEquals(shop, sent.partner().orElseThrow());
        MessageExchange exchange = condition.messageExchange().orElseThrow();
        assertEquals(customer, exchange.sender().orElseThrow());
        assertEquals(shop, exchange.receiver().orElseThrow());
        assertEquals(order, exchange.messageType().orElseThrow());
        assertEquals(List.of(exchange), layer.messageExchanges());
        assertEquals(List.of(exchange), customer.outgoingMessageExchanges());
        assertEquals(List.of(exchange), shop.incomingMessageExchanges());
        assertEquals(List.of(customerSbd), condition.containers());
    }

    @Test
    void receiveSideReusesTheExchange() {
        SubjectBehavior shopSbd = shop.createBaseBehavior("SBD_Shop");
        State receive = shopSbd.createState("Receive", State.Kind.RECEIVE);
        State handle = shopSbd.createState("Handle", State.Kind.DO);
        Transition received = shopSbd.createTransition("Received", receive, handle);
        assertEquals(Transition.Kind.RECEIVE, received.kind());
        received.setMessage(customer, order);
        assertEquals(1, model.messageExchanges().size());
        assertEquals(sent.condition().orElseThrow().messageExchange(), received.condition().orElseThrow().messageExchange());
    }

    @Test
    void setMessageOnDoTransitionIsRejected() {
        State other = customerSbd.createState("Other", State.Kind.DO);
        Transition t = customerSbd.createTransition("DoIt", done, other);
        assertThrows(IllegalStateException.class, () -> t.setMessage(shop, order));
    }

    @Test
    void initialStateMovesInsteadOfDuplicating() {
        done.setInitialState(true);
        assertTrue(done.isInitialState());
        assertFalse(sendOrder.isInitialState());
        assertEquals(done, customerSbd.initialState().orElseThrow());
        done.setInitialState(false);
        assertTrue(customerSbd.initialState().isEmpty());
    }

    @Test
    void endStateRoleCanBeRemoved() {
        done.setEndState(false);
        assertFalse(done.isEndState());
        assertTrue(customerSbd.endStates().isEmpty());
    }

    @Test
    void retargetingKeepsOneLink() {
        State other = customerSbd.createState("Other", State.Kind.DO);
        sent.setTarget(other);
        assertEquals(other, sent.target().orElseThrow());
        assertTrue(done.incomingTransitions().isEmpty());
        assertEquals(List.of(sent), other.incomingTransitions());
    }

    @Test
    void timeoutTransition() {
        State waiting = customerSbd.createState("Waiting", State.Kind.RECEIVE);
        Transition timeout = customerSbd.createTransition("TooLong", waiting, done, Transition.Kind.TIME);
        timeout.setTimeout(Duration.ofMinutes(90));
        assertEquals(Transition.Kind.TIME, timeout.kind());
        assertEquals("PT1H30M", timeout.timeout().orElseThrow());
        assertEquals(TransitionCondition.Kind.TIME, timeout.condition().orElseThrow().kind());
        assertThrows(IllegalStateException.class, () -> sent.setTimeout(Duration.ofSeconds(1)));
    }

    @Test
    void subjectKindsAndRelations() {
        Subject guard = layer.createSubject("ShopGuard", Subject.Kind.GUARD_EXTENSION);
        guard.setExtendedSubject(shop);
        assertEquals(Subject.Kind.GUARD_EXTENSION, guard.kind());
        assertEquals(shop, guard.extendedSubject().orElseThrow());
        Subject external = layer.createSubject("Bank", Subject.Kind.INTERFACE);
        assertEquals(Subject.Kind.INTERFACE, external.kind());
        external.setReferencedSubject(shop);
        assertEquals(shop, external.referencedSubject().orElseThrow());
        customer.setMaximumInstances(3);
        assertEquals(3, customer.maximumInstances().orElseThrow());
    }

    @Test
    void secondBaseBehaviorIsRejected() {
        assertThrows(IllegalStateException.class, () -> customer.createBaseBehavior("Another"));
        assertEquals(SubjectBehavior.Kind.MACRO, customer.createBehavior("Macro", SubjectBehavior.Kind.MACRO).kind());
    }

    @Test
    void genericValuesAndComments() {
        String alps = "http://www.imi.kit.edu/abstract-pass-ont#";
        done.setValue(alps + "hasSimpleSimDurationMeanValue", "PT5M", "http://www.w3.org/2001/XMLSchema#dayTimeDuration");
        assertEquals("PT5M", done.value(alps + "hasSimpleSimDurationMeanValue").orElseThrow());
        done.setComment("checked by hand");
        assertEquals("checked by hand", done.comment().orElseThrow());
        done.setComment(null);
        assertTrue(done.comment().isEmpty());
    }

    @Test
    void survivesSaveAndReload() throws IOException {
        Path file = tempDir.resolve("edited.owl");
        doc.save(file);
        PassDocument reloaded = PassDocument.load(file);
        assertTrue(reloaded.loadIssues().isEmpty(), reloaded.loadIssues().toString());
        PassProcessModel m = reloaded.processModels().get(0);
        assertEquals(Set.of("Customer", "Shop"), ids(m.subjects()));
        Transition t = reloaded.elementById("Sent").flatMap(e -> e.as(Transition.class)).orElseThrow();
        assertEquals("Order", t.messageType().flatMap(PassElement::id).orElseThrow());
        assertEquals("Shop", t.partner().flatMap(PassElement::id).orElseThrow());
        assertEquals("SendOrder", t.behavior().flatMap(SubjectBehavior::initialState).flatMap(PassElement::id).orElseThrow());
    }

    @Test
    void deletingAStateTakesItsTransitionsAndConditions() {
        sendOrder.delete();
        assertEquals(Set.of("Done"), ids(customerSbd.states()));
        assertTrue(customerSbd.transitions().isEmpty());
        assertTrue(doc.elements(TransitionCondition.class).isEmpty());
        assertTrue(done.incomingTransitions().isEmpty());
        assertTrue(doc.elementById("SendOrder").isEmpty());
        // The message exchange belongs to the subjects, not to the transition: it stays
        assertEquals(1, model.messageExchanges().size());
    }

    @Test
    void deletingASubjectTakesItsBehaviorAndExchanges() {
        customer.delete();
        assertEquals(List.of(shop), model.subjects());
        assertTrue(doc.elements(SubjectBehavior.class).isEmpty());
        assertTrue(doc.elements(State.class).isEmpty());
        assertTrue(doc.elements(Transition.class).isEmpty());
        assertTrue(doc.elements(MessageExchange.class).isEmpty());
        assertTrue(model.startSubjects().isEmpty());
        assertEquals(List.of(order), model.messageSpecifications(), "messages are not owned by a subject");
        assertTrue(layer.contents().containsAll(List.of(shop, order)));
    }

    @Test
    void deletingAMessageTakesItsExchanges() {
        order.delete();
        assertTrue(model.messageExchanges().isEmpty());
        assertTrue(sent.messageType().isEmpty());
        assertTrue(sent.condition().orElseThrow().messageExchange().isEmpty());
    }

    @Test
    void deletingTheModelEmptiesTheDocument() throws IOException {
        model.delete();
        assertTrue(doc.processModels().isEmpty());
        assertTrue(doc.elements(PassElement.class).isEmpty());
    }

    @Test
    void elementsOfAnotherDocumentAreRejected() {
        PassDocument other = PassDocument.create("http://example.org/other");
        Subject stranger = other.createProcessModel("M").createSubject("Stranger");
        assertThrows(IllegalArgumentException.class, () -> sent.setMessage(stranger, order));
    }

    static Set<String> ids(List<? extends PassElement> elements) {
        return elements.stream().map(e -> e.id().orElse(e.iri())).collect(Collectors.toSet());
    }

    @Test
    void genericLinksAndTypesWithoutJena() {
        // A link for which there is no typed method, read in both directions through the inverse property
        customerSbd.addRelated(StandardPass.hasEndState, done);
        assertTrue(customerSbd.related(StandardPass.hasEndState).contains(done));
        assertTrue(done.related(StandardPass.isEndStateOf).contains(customerSbd), "inverse read automatically");

        // Removing it removes it, even when asked from the other end
        done.removeRelated(StandardPass.isEndStateOf, customerSbd);
        assertFalse(customerSbd.related(StandardPass.hasEndState).contains(done));

        // A type the model defines itself, and a type that changes the element's kind
        String category = BASE + "#Category_Approval";
        sendOrder.addType(category);
        assertTrue(sendOrder.hasType(category));
        sendOrder.removeType(category);
        assertFalse(sendOrder.hasType(category));

        PassElement payload = doc.element(order.iri()).orElseThrow();
        assertTrue(payload.as(MessageSpecification.class).isPresent());
        assertThrows(IllegalArgumentException.class,
                () -> customerSbd.addRelated(StandardPass.hasEndState, PassDocument.create(BASE + "2")
                        .createProcessModel("Other")), "elements of another document are refused");
    }

    /**
     * Removing a statement must not take along conclusions that other statements still support: a state that stops
     * being the initial state stays a state (found by the conformance suite; Jena's forward rules retracted the type
     * State, derived from both InitialStateOfBehavior and ReceiveState).
     */
    @Test
    void removingAStatementKeepsWhatOtherStatementsStillImply() {
        State receive = customerSbd.createState("Receive", State.Kind.RECEIVE);
        receive.setInitialState(true);
        sendOrder.setInitialState(true);   // Receive loses the initial-state role

        PassElement again = doc.elementById("Receive").orElseThrow();
        assertTrue(again instanceof State, "still a state: " + again.getClass());
        assertTrue(again.hasType(StandardPass.State));
        assertTrue(customerSbd.states().contains(again));
        assertEquals(sendOrder, customerSbd.initialState().orElseThrow());

        // the same for a removed type and a removed link
        receive.addType(StandardPass.EndState);
        receive.removeType(StandardPass.EndState);
        assertTrue(doc.elementById("Receive").orElseThrow() instanceof State);
        customerSbd.removeRelated(StandardPass.contains, receive);
        customerSbd.addRelated(StandardPass.contains, receive);
        assertTrue(customerSbd.states().contains(doc.elementById("Receive").orElseThrow()));
    }
}
