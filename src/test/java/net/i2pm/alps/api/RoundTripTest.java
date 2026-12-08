package net.i2pm.alps.api;

import net.i2pm.alps.core.GraphDocument;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.vocabulary.RDF;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Saving and reloading must not lose or add anything; new models must be creatable from scratch. */
class RoundTripTest {

    @TempDir
    Path tempDir;

    @Test
    void savingWritesExactlyTheLoadedStatements() throws IOException {
        Path source = LoadFixtureTest.fixtureCopy(tempDir);
        GraphDocument original = (GraphDocument) PassDocument.load(source);
        for (String name : new String[] {"copy.owl", "copy.ttl", "copy.nt", "copy.jsonld"}) {
            Path target = tempDir.resolve(name);
            original.save(target, SaveOptions.defaults().linksAsStated());
            GraphDocument reloaded = (GraphDocument) PassDocument.load(target);
            assertTrue(original.rawModel().isIsomorphicWith(reloaded.rawModel()),
                    () -> name + " differs from the original");
            // Nothing inferred leaks into the file
            assertEquals(original.rawModel().size(), reloaded.rawModel().size(), name);
        }
    }

    @Test
    void savingByDefaultAddsOnlyReverseLinks() throws IOException {
        GraphDocument original = (GraphDocument) PassDocument.load(LoadFixtureTest.fixtureCopy(tempDir));
        Path target = tempDir.resolve("both.owl");
        original.save(target);
        GraphDocument reloaded = (GraphDocument) PassDocument.load(target);
        assertTrue(reloaded.rawModel().containsAll(original.rawModel()), "everything stated is still there");
        assertTrue(reloaded.rawModel().size() > original.rawModel().size(), "reverse links were added");
        // Only links were added: no inferred types, and the inferred view is the same
        assertEquals(original.rawModel().listStatements(null, RDF.type, (RDFNode) null).toList().size(),
                reloaded.rawModel().listStatements(null, RDF.type, (RDFNode) null).toList().size());
        assertTrue(original.model().isIsomorphicWith(reloaded.model()), "same meaning");
        // Saving again changes nothing more
        Path again = tempDir.resolve("again.owl");
        reloaded.save(again);
        assertTrue(reloaded.rawModel().isIsomorphicWith(((GraphDocument) PassDocument.load(again)).rawModel()));
    }

    @Test
    void createSaveAndReload() throws IOException {
        PassDocument doc = PassDocument.create("http://example.org/alps-test/new-model");
        PassProcessModel model = doc.createProcessModel("NewModel");
        model.setLabel("New model", "en");
        ModelLayer layer = model.createLayer("Base");
        Subject clerk = layer.createSubject("Clerk");
        clerk.setLabel("Clerk", "en");
        clerk.setLabel("Sachbearbeiter", "de");
        clerk.setLabel("Clerk (renamed)", "en");

        Path file = tempDir.resolve("new model.owl");
        doc.save(file);
        PassDocument reloaded = PassDocument.load(file);

        PassProcessModel m = reloaded.processModels().get(0);
        assertEquals("New model", m.label().orElseThrow());
        assertEquals(1, m.layers().size());
        Subject s = m.subjects().get(0);
        assertEquals("Clerk", s.id().orElseThrow());
        assertEquals("Clerk (renamed)", s.label().orElseThrow());
        assertEquals("Sachbearbeiter", s.labels().get("de"));
        assertEquals(2, s.labels().size());
        assertEquals("http://example.org/alps-test/new-model#Clerk", s.iri());
    }

    @Test
    void idsBecomeSafeIrisAndMustBeUnique() {
        PassDocument doc = PassDocument.create("http://example.org/alps-test/ids");
        PassProcessModel model = doc.createProcessModel("M");
        Subject s = model.createSubject("Order clerk #1");
        assertEquals("http://example.org/alps-test/ids#Order_clerk__1", s.iri());
        assertEquals("Order clerk #1", s.id().orElseThrow());
        assertThrows(IllegalArgumentException.class, () -> model.createSubject("Order clerk #1"));
    }

    @Test
    void unreadableInputIsAnIOException() throws IOException {
        byte[] garbage = "this is not turtle <<<".getBytes(StandardCharsets.UTF_8);
        assertThrows(IOException.class,
                () -> PassDocument.load(new ByteArrayInputStream(garbage), RdfFormat.TURTLE, "http://example.org/x"));
        Path unknown = Files.writeString(tempDir.resolve("model.txt"), "");
        assertThrows(IOException.class, () -> PassDocument.load(unknown));
    }
}
