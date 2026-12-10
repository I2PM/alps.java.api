package net.i2pm.alps.core;

import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.vocab.StandardPass;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ResourceFactory;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Editing keeps the inferences up to date edit by edit: they must equal a full recomputation, and editing stays fast. */
class IncrementalInferenceTest {

    @Test
    void incrementalInferencesEqualAFullRecomputationAndEditingStaysFast() {
        PassDocument doc = PassDocument.create("http://example.org/incremental");
        ModelLayer layer = doc.createProcessModel("M").createLayer("L", ModelLayer.Kind.BASE);
        Subject shop = layer.createSubject("Shop");
        Subject clerk = layer.createSubject("Clerk");
        MessageSpecification order = layer.createMessageSpecification("Order");
        SubjectBehavior sbd = shop.createBaseBehavior("SBD");
        long started = System.nanoTime();
        State prev = null;
        for (int i = 0; i < 500; i++) {
            State s = sbd.createState("S" + i, i % 3 == 0 ? State.Kind.SEND : State.Kind.DO);
            if (prev != null) {
                Transition t = sbd.createTransition("T" + i, prev, s);
                if (prev.kind() == State.Kind.SEND) t.setMessage(clerk, order);
            }
            prev = s;
            sbd.states(); // read between edits, as building code does
        }
        prev.setEndState(true);
        // removals, each checked against a full recomputation below
        List<State> states = sbd.states();
        for (Transition t : sbd.transitions().subList(0, 50)) t.setTarget(states.get(0)); // a removal and an addition
        states.get(2).setInitialState(true); // the old initial state loses its type, but stays a state
        for (int i = 3; i < 200; i += 3) states.get(i).delete(); // cascading deletes
        prev.setEndState(false);
        sbd.createState("After", State.Kind.DO);
        assertTrue(states.get(0).hasType(StandardPass.State));
        long millis = (System.nanoTime() - started) / 1_000_000;
        assertTrue(millis < 10_000, "took " + millis + " ms");

        assertEquals(fullRecomputation(doc), statements(((GraphDocument) doc).model().getGraph()));
    }

    @Test
    void directEditsOfTheRawModelAreFollowed() {
        PassDocument doc = PassDocument.create("http://example.org/direct");
        SubjectBehavior sbd = doc.createProcessModel("M").createLayer("L", ModelLayer.Kind.BASE).createSubject("S")
                .createBaseBehavior("B");
        State a = sbd.createState("A", State.Kind.DO);
        Model raw = ((GraphDocument) doc).rawModel();
        raw.add(raw.getResource(a.iri()), raw.createProperty(StandardPass.NS + "isEndStateOf"), raw.getResource(sbd.iri()));
        assertTrue(sbd.endStates().stream().anyMatch(s -> s.iri().equals(a.iri())), "the inverse of a direct edit is inferred");
        raw.removeAll(raw.getResource(a.iri()), null, null); // a bulk removal: one event for all statements
        assertTrue(sbd.endStates().isEmpty());
        assertEquals(fullRecomputation(doc), statements(((GraphDocument) doc).model().getGraph()));
        assertTrue(!((GraphDocument) doc).model().contains(ResourceFactory.createResource(a.iri()), RDF.type));
    }

    private static Set<Triple> fullRecomputation(PassDocument doc) {
        Graph raw = ((GraphDocument) doc).rawModel().getGraph();
        return statements(Inference.materialize(raw, Inference.Hierarchy.of(raw)));
    }

    private static Set<Triple> statements(Graph g) {
        return new HashSet<>(g.find().toList());
    }
}
