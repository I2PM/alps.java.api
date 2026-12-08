package net.i2pm.alps.api;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The finer-grained reading API (kinds, conditions, relations, generic access) on the order-process fixture. */
class ModelReadingTest {

    static final String ALPS = "http://www.imi.kit.edu/abstract-pass-ont#";
    static final String PASS = "http://www.i2pm.net/standard-pass-ont#";

    @TempDir
    static Path tempDir;

    static PassDocument doc;
    static PassProcessModel model;

    @BeforeAll
    static void load() throws IOException {
        doc = PassDocument.load(LoadFixtureTest.fixtureCopy(tempDir));
        model = doc.processModels().get(0);
    }

    static <T extends PassElement> T byId(String id, Class<T> kind) {
        return doc.elementById(id).flatMap(e -> e.as(kind)).orElseThrow(() -> new AssertionError("no " + kind.getSimpleName() + " " + id));
    }

    @Test
    void subjectKinds() {
        assertEquals(Subject.Kind.FULLY_SPECIFIED, byId("Customer", Subject.class).kind());
        Subject guard = byId("Shop_Guard", Subject.class);
        assertEquals(Subject.Kind.GUARD_EXTENSION, guard.kind());
        assertEquals(byId("Shop", Subject.class), guard.extendedSubject().orElseThrow());
        assertFalse(guard.isFullySpecified());
    }

    @Test
    void layerKindsAndModel() {
        ModelLayer guardLayer = byId("GuardLayer", ModelLayer.class);
        assertEquals(ModelLayer.Kind.STANDARD, guardLayer.kind());
        assertEquals(model, guardLayer.processModel().orElseThrow());
        ModelLayer base = byId("BaseLayer", ModelLayer.class);
        assertEquals(List.of(byId("OrderExchange", MessageExchange.class)), base.messageExchanges());
        assertEquals(List.of(byId("OrderMessage", MessageSpecification.class)), base.messageSpecifications());
    }

    @Test
    void modelCollectsInteractionAcrossLayers() {
        assertEquals(1, model.messageExchanges().size());
        assertEquals(1, model.messageSpecifications().size());
    }

    @Test
    void behaviorKindsAndEndStates() {
        SubjectBehavior customer = byId("SBD_Customer", SubjectBehavior.class);
        // Typed only SubjectBehavior, but linked by containsBaseBehavior
        assertEquals(SubjectBehavior.Kind.BASE, customer.kind());
        assertEquals(List.of(byId("C_Done", State.class)), customer.endStates());
        assertEquals(1, customer.priority().orElseThrow());
    }

    @Test
    void stateKnowsItsBehavior() {
        State done = byId("C_Done", State.class);
        assertEquals(byId("SBD_Customer", SubjectBehavior.class), done.behavior().orElseThrow());
        assertEquals(State.Kind.DO, done.kind());
        assertFalse(done.isAbstract());
    }

    @Test
    void sendTransitionCondition() {
        Transition t = byId("C_T1", Transition.class);
        assertEquals(Transition.AlpsType.NONE, t.alpsType());
        TransitionCondition c = t.condition().orElseThrow();
        assertEquals(TransitionCondition.Kind.SEND, c.kind());
        assertEquals(t, c.transition().orElseThrow());
        assertEquals(byId("OrderMessage", MessageSpecification.class), t.messageType().orElseThrow());
        assertEquals(byId("Shop", Subject.class), t.partner().orElseThrow());
        assertEquals(byId("SBD_Customer", SubjectBehavior.class), t.behavior().orElseThrow());
    }

    @Test
    void receiveTransitionCondition() {
        Transition t = byId("S_T1", Transition.class);
        assertEquals(TransitionCondition.Kind.RECEIVE, t.condition().orElseThrow().kind());
        assertEquals(byId("Customer", Subject.class), t.partner().orElseThrow());
        assertTrue(t.timeout().isEmpty());
    }

    @Test
    void messageSpecificationKnowsItsExchanges() {
        MessageSpecification order = byId("OrderMessage", MessageSpecification.class);
        assertEquals(List.of(byId("OrderExchange", MessageExchange.class)), order.exchanges());
    }

    @Test
    void containers() {
        Subject shop = byId("Shop", Subject.class);
        assertEquals(List.of(byId("BaseLayer", ModelLayer.class)), shop.containers());
        // SBD_Shop: contained by the layer, and by the subject (containsBehavior and belongsTo)
        assertTrue(byId("SBD_Shop", SubjectBehavior.class).containers().contains(shop));
    }

    @Test
    void genericPropertyAccess() {
        Subject customer = byId("Customer", Subject.class);
        assertEquals("1", customer.value(PASS + "hasMaximumSubjectInstanceRestriction").orElseThrow());
        assertEquals(List.of(byId("OrderExchange", MessageExchange.class)),
                customer.related(PASS + "hasOutgoingMessageExchange"));
        Subject guard = byId("Shop_Guard", Subject.class);
        assertEquals(List.of(byId("Shop", Subject.class)), guard.related(ALPS + "extends"));
        assertTrue(customer.values(ALPS + "hasExecutionCostPerHour").isEmpty());
    }
}
