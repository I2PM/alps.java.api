package net.i2pm.alps.api;

import net.i2pm.alps.vocab.StandardPass;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Reads the order-process fixture through the public API only. */
class LoadFixtureTest {

    static final String FIXTURE = "/models/order-process.ttl";

    @TempDir
    static Path tempDir;

    static PassDocument doc;
    static PassProcessModel model;

    /** Copies the fixture to a folder whose name contains spaces, as on many Windows machines. */
    static Path fixtureCopy(Path dir) throws IOException {
        Path folder = Files.createDirectories(dir.resolve("folder with spaces"));
        Path file = folder.resolve("order process.ttl");
        try (InputStream in = LoadFixtureTest.class.getResourceAsStream(FIXTURE)) {
            Files.copy(in, file);
        }
        return file;
    }

    @BeforeAll
    static void load() throws IOException {
        doc = PassDocument.load(fixtureCopy(tempDir));
        List<PassProcessModel> models = doc.processModels();
        assertEquals(1, models.size());
        model = models.get(0);
    }

    <T extends PassElement> T byId(String id, Class<T> kind) {
        return doc.elementById(id).flatMap(e -> e.as(kind)).orElseThrow(() -> new AssertionError("no " + kind.getSimpleName() + " " + id));
    }

    @Test
    void baseIriIsTheDeclaredOntology() {
        assertEquals("http://example.org/alps-test/order-process", doc.baseIri());
    }

    @Test
    void processModelIdAndLabels() {
        assertEquals("OrderProcess", model.id().orElseThrow());
        assertEquals("Order process", model.label().orElseThrow());
        assertEquals("Bestellprozess", model.labels().get("de"));
    }

    @Test
    void layers() {
        List<ModelLayer> layers = model.layers();
        assertEquals(2, layers.size());
        ModelLayer guard = byId("GuardLayer", ModelLayer.class);
        ModelLayer base = byId("BaseLayer", ModelLayer.class);
        assertEquals(2, guard.priority().orElseThrow());
        assertEquals(List.of(base), guard.extendedLayers());
        assertEquals(2, base.subjects().size());
    }

    @Test
    void subjectsAndStartSubject() {
        Subject customer = byId("Customer", Subject.class);
        Subject shop = byId("Shop", Subject.class);
        // In ALPS_ONT a GuardExtension is a SubjectExtension, which is a Subject: so it counts as a subject.
        Subject guard = byId("Shop_Guard", Subject.class);
        assertEquals(List.of(customer, shop, guard), model.subjects().stream()
                .sorted((a, b) -> a.id().orElseThrow().compareTo(b.id().orElseThrow())).toList());
        assertFalse(guard.isFullySpecified());
        assertEquals(List.of(customer), model.startSubjects());
        assertTrue(customer.isStartSubject());
        assertFalse(shop.isStartSubject());
        assertTrue(customer.isFullySpecified());
        assertEquals(1, customer.maximumInstances().orElseThrow());
    }

    @Test
    void behaviors() {
        Subject customer = byId("Customer", Subject.class);
        assertEquals(1, customer.behaviors().size());
        SubjectBehavior sbd = customer.baseBehavior().orElseThrow();
        assertEquals(customer, sbd.subject().orElseThrow());
        assertEquals(2, sbd.states().size());
        assertEquals(1, sbd.transitions().size());
    }

    @Test
    void statesHaveKindsAndRoles() {
        State receive = byId("S_Receive", State.class);
        State handle = byId("S_Handle", State.class);
        assertEquals(State.Kind.RECEIVE, receive.kind());
        assertTrue(receive.isInitialState());
        assertFalse(receive.isEndState());
        // DoState that is also an EndState: one element, one view, two roles
        assertEquals(State.Kind.DO, handle.kind());
        assertTrue(handle.isEndState());
        assertFalse(handle.isInitialState());
        assertEquals(receive, byId("SBD_Shop", SubjectBehavior.class).initialState().orElseThrow());
    }

    @Test
    void transitions() {
        Transition t = byId("C_T1", Transition.class);
        assertEquals(Transition.Kind.SEND, t.kind());
        assertEquals(byId("C_SendOrder", State.class), t.source().orElseThrow());
        assertEquals(byId("C_Done", State.class), t.target().orElseThrow());
        assertEquals("C_T1_Condition", t.condition().orElseThrow().id().orElseThrow());
        assertEquals(List.of(t), byId("C_SendOrder", State.class).outgoingTransitions());
        assertEquals(List.of(t), byId("C_Done", State.class).incomingTransitions());
    }

    @Test
    void messageExchange() {
        MessageExchange exchange = byId("OrderExchange", MessageExchange.class);
        assertEquals(byId("Customer", Subject.class), exchange.sender().orElseThrow());
        assertEquals(byId("Shop", Subject.class), exchange.receiver().orElseThrow());
        assertEquals("Order", exchange.messageType().orElseThrow().label().orElseThrow());
        assertEquals(List.of(exchange), byId("Shop", Subject.class).incomingMessageExchanges());
    }

    @Test
    void modelLocalClassIsUnderstoodThroughInference() {
        MessageSpecification order = byId("OrderMessage", MessageSpecification.class);
        PassElement payload = order.payloads().get(0);
        // Typed only with a class defined inside the model file, which refines PayloadDataObjectDefinition
        assertTrue(payload.hasType(StandardPass.PayloadDataObjectDefinition.getURI()));
        assertTrue(payload.hasType(StandardPass.PASSProcessModelElement.getURI()));
    }

    @Test
    void unknownTypesAreKept() {
        PassElement audit = doc.elementById("Shop_Audit").orElseThrow();
        assertTrue(audit.typeIris().contains("http://example.org/other-tool#AuditNote"));
        assertTrue(audit.as(Subject.class).isEmpty());
        assertTrue(model.allElements(PassElement.class).contains(audit));
    }
}
