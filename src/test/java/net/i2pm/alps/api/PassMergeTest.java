package net.i2pm.alps.api;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The three-way merge (alps.conformance FORMAT.md, merges). */
class PassMergeTest {

    static final String M = "http://example.org/merge#";
    String baseText;

    /** A customer who sends an order and is done. */
    @BeforeEach
    void base() throws IOException {
        PassDocument doc = PassDocument.create("http://example.org/merge");
        ModelLayer layer = doc.createProcessModel("Model").createLayer("Layer");
        Subject customer = layer.createSubject("Customer");
        customer.setLabel("Customer", "en");
        Subject shop = layer.createSubject("Shop");
        MessageSpecification order = layer.createMessageSpecification("Order");
        SubjectBehavior sbd = customer.createBaseBehavior("SBD");
        State send = sbd.createState("Send", State.Kind.SEND);
        State done = sbd.createState("Done", State.Kind.DO);
        done.setEndState(true);
        sbd.createTransition("T", send, done).setMessage(shop, order);
        baseText = canonical(doc);
    }

    PassDocument copy() throws IOException {
        return PassDocument.load(new ByteArrayInputStream(baseText.getBytes(StandardCharsets.UTF_8)),
                RdfFormat.TURTLE, "http://example.org/merge");
    }

    static String canonical(PassDocument doc) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out, RdfFormat.CANONICAL_TURTLE);
        return out.toString(StandardCharsets.UTF_8);
    }

    static <T extends PassElement> T get(PassDocument doc, String id, Class<T> kind) {
        return doc.elementById(id, kind).orElseThrow();
    }

    static List<String> texts(PassMerge.Result r) {
        return r.conflicts().stream().map(PassMerge.Conflict::text).toList();
    }

    @Test
    void independentChangesMergeCleanly() throws IOException {
        PassDocument ours = copy();
        get(ours, "Customer", Subject.class).setLabel("Client", "en");
        PassDocument theirs = copy();
        SubjectBehavior sbd = get(theirs, "SBD", SubjectBehavior.class);
        State check = sbd.createState("Check", State.Kind.DO);
        Transition t = get(theirs, "T", Transition.class);
        State done = t.target().orElseThrow();
        t.setTarget(check);
        sbd.createTransition("T2", check, done);

        PassMerge.Result r = PassMerge.threeWay(copy(), ours, theirs);
        assertTrue(r.clean(), texts(r).toString());
        assertEquals("Client", get(r.merged(), "Customer", Subject.class).label().orElseThrow());
        assertEquals("Check", get(r.merged(), "T", Transition.class).target().flatMap(PassElement::id).orElseThrow());
        assertTrue(r.merged().validate().conforms());
        // Merging is symmetric in its result
        assertEquals(canonical(r.merged()), canonical(PassMerge.threeWay(copy(), theirs, ours).merged()));
    }

    @Test
    void bothChangingOneValueConflicts() throws IOException {
        PassDocument ours = copy();
        get(ours, "Customer", Subject.class).setLabel("Client", "en");
        PassDocument theirs = copy();
        get(theirs, "Customer", Subject.class).setLabel("Buyer", "en");
        get(theirs, "Customer", Subject.class).setLabel("Kunde", "de");   // a different key: no conflict

        PassMerge.Result r = PassMerge.threeWay(copy(), ours, theirs);
        assertEquals(List.of("VALUE <" + M + "Customer> <http://www.i2pm.net/standard-pass-ont#hasModelComponentLabel> @en"
                + " | base: \"Customer\"@en | ours: \"Client\"@en | theirs: \"Buyer\"@en"), texts(r));
        assertEquals(PassMerge.Kind.VALUE, r.conflicts().get(0).kind());
        assertEquals(java.util.Map.of("de", "Kunde", "en", "Buyer"), get(r.merged(), "Customer", Subject.class).labels(),
                "both values are kept; of two English labels, labels() shows the smaller");
    }

    @Test
    void bothRetargetingATransitionConflicts() throws IOException {
        PassDocument ours = copy();
        SubjectBehavior sbdO = get(ours, "SBD", SubjectBehavior.class);
        get(ours, "T", Transition.class).setTarget(sbdO.createState("A", State.Kind.DO));
        PassDocument theirs = copy();
        SubjectBehavior sbdT = get(theirs, "SBD", SubjectBehavior.class);
        get(theirs, "T", Transition.class).setTarget(sbdT.createState("B", State.Kind.DO));

        List<String> conflicts = texts(PassMerge.threeWay(copy(), ours, theirs));
        assertTrue(conflicts.contains("VALUE <" + M + "T> <http://www.i2pm.net/standard-pass-ont#hasTargetState>"
                + " | base: <" + M + "Done> | ours: <" + M + "A> | theirs: <" + M + "B>"), conflicts.toString());
    }

    @Test
    void deletingWhatTheOtherSideChangedConflicts() throws IOException {
        PassDocument ours = copy();
        get(ours, "Done", State.class).delete();
        PassDocument theirs = copy();
        get(theirs, "Done", State.class).setLabel("Finished", "en");

        List<String> conflicts = texts(PassMerge.threeWay(copy(), ours, theirs));
        assertTrue(conflicts.contains("DELETED <" + M + "Done> | deleted in ours, changed in theirs"), conflicts.toString());
        // The other way round
        List<String> reverse = texts(PassMerge.threeWay(copy(), theirs, ours));
        assertTrue(reverse.contains("DELETED <" + M + "Done> | deleted in theirs, changed in ours"), reverse.toString());
    }

    @Test
    void newValidationErrorsConflict() throws IOException {
        // Both retarget T: the merged transition has two targets, which neither side had
        PassDocument ours = copy();
        get(ours, "T", Transition.class).setTarget(get(ours, "SBD", SubjectBehavior.class).createState("A", State.Kind.DO));
        PassDocument theirs = copy();
        get(theirs, "T", Transition.class).setTarget(get(theirs, "SBD", SubjectBehavior.class).createState("B", State.Kind.DO));
        assertTrue(ours.validate().conforms());
        assertTrue(theirs.validate().conforms());

        PassMerge.Result r = PassMerge.threeWay(copy(), ours, theirs);
        List<String> invalid = r.conflicts().stream().filter(c -> c.kind() == PassMerge.Kind.INVALID)
                .map(PassMerge.Conflict::text).toList();
        assertFalse(invalid.isEmpty(), texts(r).toString());
        for (String line : invalid) assertTrue(line.startsWith("INVALID ") && line.contains(" | "), line);
        assertEquals(r.merged().validate().errors().size(), invalid.size(), "every error of the merge is new here");
    }

    @Test
    void theDirectionOfALinkDoesNotMatter() throws IOException {
        // ours is the same model written with links as stated: no change, so theirs' edit is the result
        ByteArrayOutputStream asStated = new ByteArrayOutputStream();
        copy().save(asStated, RdfFormat.N_TRIPLES, SaveOptions.defaults().linksAsStated());
        PassDocument ours = PassDocument.load(new ByteArrayInputStream(asStated.toByteArray()), RdfFormat.N_TRIPLES,
                "http://example.org/merge");
        PassDocument theirs = copy();
        get(theirs, "Shop", Subject.class).setLabel("Shop", "en");
        PassMerge.Result r = PassMerge.threeWay(copy(), ours, theirs);
        assertTrue(r.clean(), texts(r).toString());
        assertEquals(canonical(theirs), canonical(r.merged()));
    }

    @Test
    void addedOnBothSidesFromNothing() throws IOException {
        PassDocument empty = PassDocument.create("http://example.org/merge");
        PassMerge.Result r = PassMerge.threeWay(empty, copy(), copy());
        assertTrue(r.clean(), texts(r).toString());
        assertEquals(baseText, canonical(r.merged()));
    }
}
