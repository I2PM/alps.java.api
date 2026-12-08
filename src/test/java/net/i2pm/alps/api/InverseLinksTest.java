package net.i2pm.alps.api;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Links stated in only one direction can be read from both ends, and editing a link removes it in every
 * direction it was stated.
 */
class InverseLinksTest {

    static final String PASS = "http://www.i2pm.net/standard-pass-ont#";
    static final String ALPS = "http://www.imi.kit.edu/abstract-pass-ont#";
    static final String BASE = "http://example.org/inverse#";

    /**
     * A behavior with two states. The transition is stated from the state side only (hasOutgoingTransition,
     * hasIncomingTransition); the message exchange only from the subjects' side; containment only by belongsTo.
     */
    static final String ONE_DIRECTION = """
            @prefix pass: <%s> .
            @prefix alps: <%s> .
            @prefix : <%s> .
            :Model a pass:PASSProcessModel ; pass:hasModelComponentID "Model" .
            :A a pass:FullySpecifiedSubject ; pass:hasModelComponentID "A" ; pass:belongsTo :Model ;
                pass:hasOutgoingMessageExchange :X .
            :B a pass:FullySpecifiedSubject ; pass:hasModelComponentID "B" ; pass:belongsTo :Model ;
                pass:hasIncomingMessageExchange :X .
            :Msg a pass:MessageSpecification ; pass:hasModelComponentID "Msg" ; pass:belongsTo :Model .
            :X a pass:MessageExchange ; pass:hasModelComponentID "X" ; pass:belongsTo :Model ;
                pass:hasMessageType :Msg .
            :SBD a pass:SubjectBaseBehavior ; pass:hasModelComponentID "SBD" ; pass:belongsTo :A .
            :S1 a pass:DoState, pass:InitialStateOfBehavior ; pass:hasModelComponentID "S1" ; pass:belongsTo :SBD ;
                pass:hasOutgoingTransition :T .
            :S2 a pass:DoState ; pass:hasModelComponentID "S2" ; pass:belongsTo :SBD ;
                pass:hasIncomingTransition :T .
            :S3 a pass:DoState ; pass:hasModelComponentID "S3" ; pass:belongsTo :SBD .
            :T a pass:DoTransition ; pass:hasModelComponentID "T" ; pass:belongsTo :SBD .
            :SubA2 a alps:SubjectExtension ; pass:hasModelComponentID "A2" ; alps:extends :A .
            """.formatted(PASS, ALPS, BASE);

    static PassDocument load(String turtle) throws IOException {
        return PassDocument.load(new ByteArrayInputStream(turtle.getBytes(StandardCharsets.UTF_8)),
                RdfFormat.TURTLE, BASE);
    }

    static <T extends PassElement> T byId(PassDocument doc, String id, Class<T> kind) {
        return kind.cast(doc.elementById(id).orElseThrow());
    }

    static String turtle(PassDocument doc) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out, RdfFormat.N_TRIPLES);
        return out.toString(StandardCharsets.UTF_8);
    }

    @Test
    void linksStatedOneWayReadFromBothEnds() throws IOException {
        PassDocument doc = load(ONE_DIRECTION);
        Transition t = byId(doc, "T", Transition.class);
        State s1 = byId(doc, "S1", State.class);
        State s2 = byId(doc, "S2", State.class);
        assertEquals(Optional.of(s1), t.source());
        assertEquals(Optional.of(s2), t.target());
        // Through the generic access too, which has no hand-written second direction
        assertEquals(List.of(s1), t.related(PASS + "hasSourceState"));
        assertEquals(List.of(t), s2.related(PASS + "hasIncomingTransition"));

        MessageExchange x = byId(doc, "X", MessageExchange.class);
        assertEquals(Optional.of(byId(doc, "A", Subject.class)), x.sender());
        assertEquals(Optional.of(byId(doc, "B", Subject.class)), x.receiver());

        PassProcessModel model = byId(doc, "Model", PassProcessModel.class);
        assertTrue(model.related(PASS + "contains").contains(x), "contains is the inverse of belongsTo");

        Subject a = byId(doc, "A", Subject.class);
        assertEquals(List.of(byId(doc, "A2", Subject.class)), a.related(ALPS + "isExtendedBy"));
    }

    @Test
    void savingWritesBothDirectionsByDefault() throws IOException {
        PassDocument doc = load(ONE_DIRECTION);
        String saved = turtle(doc);
        assertTrue(saved.contains("<" + BASE + "T> <" + PASS + "hasSourceState> <" + BASE + "S1>"));
        assertTrue(saved.contains("<" + BASE + "SubA2> <" + ALPS + "extends> <" + BASE + "A>"));
        assertTrue(saved.contains("<" + BASE + "A> <" + ALPS + "isExtendedBy> <" + BASE + "SubA2>"));
        assertTrue(saved.contains("<" + BASE + "Model> <" + PASS + "contains> <" + BASE + "X>"));

        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out, RdfFormat.N_TRIPLES, SaveOptions.defaults().linksAsStated());
        String asStated = out.toString(StandardCharsets.UTF_8);
        assertFalse(asStated.contains("hasSourceState"), "inferred inverses are not written");
        assertFalse(asStated.contains("isExtendedBy"));
    }

    @Test
    void changingALinkRemovesEveryStatedDirection() throws IOException {
        PassDocument doc = load(ONE_DIRECTION);
        Transition t = byId(doc, "T", Transition.class);
        State s1 = byId(doc, "S1", State.class);
        State s3 = byId(doc, "S3", State.class);

        t.setTarget(s3);
        assertEquals(Optional.of(s3), t.target());
        assertTrue(byId(doc, "S2", State.class).incomingTransitions().isEmpty(),
                "the old link was stated only as S2 hasIncomingTransition T, and is gone");
        assertEquals(List.of(t), s3.incomingTransitions());

        t.setSource(s3);
        assertTrue(s1.outgoingTransitions().isEmpty());
        assertEquals(Optional.of(s3), t.source());
    }

    @Test
    void bothDirectionsStatedAreBothRemoved() throws IOException {
        PassDocument doc = load(ONE_DIRECTION + """
                :X pass:hasSender :A .
                """);
        MessageExchange x = byId(doc, "X", MessageExchange.class);
        Subject b = byId(doc, "B", Subject.class);
        x.setSender(b);
        assertEquals(Optional.of(b), x.sender());
        assertTrue(byId(doc, "A", Subject.class).outgoingMessageExchanges().isEmpty());
        String saved = turtle(doc);
        assertFalse(saved.contains("<" + BASE + "A> <" + PASS + "hasOutgoingMessageExchange>"));
        assertFalse(saved.contains("<" + BASE + "X> <" + PASS + "hasSender> <" + BASE + "A>"));
    }

    @Test
    void genericRemovalOfAnInferredLinkRemovesTheStatedInverse() throws IOException {
        PassDocument doc = load(ONE_DIRECTION);
        Subject a = byId(doc, "A", Subject.class);
        Subject a2 = byId(doc, "A2", Subject.class);
        assertEquals(Optional.of(a), a2.extendedSubject());
        a2.setExtendedSubject(null);
        assertTrue(a.related(ALPS + "isExtendedBy").isEmpty());
        assertFalse(turtle(doc).contains("extends"));
    }

    @Test
    void deletingAStateStatedOneWayRemovesItsTransitions() throws IOException {
        PassDocument doc = load(ONE_DIRECTION);
        byId(doc, "S1", State.class).delete();
        assertTrue(doc.elementById("T").isEmpty(), "T hangs on S1 only through S1 hasOutgoingTransition T");
        assertTrue(byId(doc, "S2", State.class).incomingTransitions().isEmpty());
    }
}
