package net.i2pm.alps.api;

import net.i2pm.alps.core.GraphDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** JSON-LD: loading (also from .owl files), IRI repair with the same rules as RDF/XML, saving. */
class JsonLdLoadingTest {

    @TempDir
    Path tempDir;

    Path fixture(String fileName) throws IOException {
        Path file = tempDir.resolve(fileName);
        try (InputStream in = getClass().getResourceAsStream("/models/invalid-iris.jsonld")) {
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
        }
        return file;
    }

    @Test
    void repairsIrisLikeRdfXml() throws IOException {
        PassDocument doc = PassDocument.load(fixture("model.jsonld"));

        Subject subject = doc.elementById("[Test]_Subject").flatMap(e -> e.as(Subject.class)).orElseThrow();
        // Same repaired IRI as for the RDF/XML fixture: the compact IRI, the context prefix and the full IRI agree
        assertEquals("http://example.org/models/SID%2018#%5BTest%5D_Subject", subject.iri());
        PassProcessModel model = doc.processModels().get(0);
        assertEquals("http://example.org/models/SID%2018#%5BTest%5D_Model", model.iri());
        assertEquals(List.of(subject), model.subjects());
        assertEquals("http://example.org/models/SID%2018", doc.baseIri());
        assertEquals("http://example.org/models/valid#Untouched", doc.elementById("Untouched").orElseThrow().iri());

        List<LoadIssue> issues = doc.loadIssues();
        assertTrue(issues.stream().allMatch(i -> i.kind() == LoadIssue.Kind.IRI_REPAIRED));
        LoadIssue full = issues.stream()
                .filter(i -> i.original().equals("http://example.org/models/SID 18#[Test]_Subject")).findFirst().orElseThrow();
        assertEquals(2, full.occurrences());
        assertEquals(17, full.line());
        assertTrue(issues.stream().anyMatch(i -> i.original().equals("sid:[Test]_Model")));
        assertTrue(issues.stream().anyMatch(i -> i.original().equals("http://example.org/other#a property")));
    }

    @Test
    void literalsAreNotTouched() throws IOException {
        GraphDocument doc = (GraphDocument) PassDocument.load(fixture("model.jsonld"));
        Subject subject = doc.elementById("[Test]_Subject").flatMap(e -> e.as(Subject.class)).orElseThrow();
        assertEquals("Subject [x]", subject.label().orElseThrow());
        String literal = doc.rawModel()
                .listObjectsOfProperty(doc.rawModel().createProperty("http://example.org/other#a%20property"))
                .next().asLiteral().getString();
        assertEquals("a literal with spaces [kept]", literal);
    }

    @Test
    void jsonLdInAnOwlFileIsRecognizedByContent() throws IOException {
        PassDocument doc = PassDocument.load(fixture("saved by protege.owl"));
        assertEquals(1, doc.processModels().size());
    }

    @Test
    void strictModeRefuses() throws IOException {
        Path file = fixture("model.jsonld");
        IOException e = assertThrows(IOException.class, () -> PassDocument.load(file, LoadOptions.defaults().strict()));
        assertTrue(e.getMessage().contains("line 17: invalid IRI <http://example.org/models/SID 18#[Test]_Subject>"),
                e.getMessage());
    }

    @Test
    void sameIrisAsTheRdfXmlFixture() throws IOException {
        PassDocument json = PassDocument.load(fixture("model.jsonld"));
        Path owl = tempDir.resolve("invalid iris.owl");
        try (InputStream in = getClass().getResourceAsStream("/models/invalid-iris.owl")) {
            Files.copy(in, owl);
        }
        PassDocument xml = PassDocument.load(owl);
        for (String id : List.of("[Test]_Model", "[Test]_Subject", "Untouched")) {
            assertEquals(xml.elementById(id).orElseThrow().iri(), json.elementById(id).orElseThrow().iri(), id);
        }
    }

    @Test
    void notJsonIsAnIOException() throws IOException {
        Path broken = Files.writeString(tempDir.resolve("broken.jsonld"), "{ \"@id\": ");
        assertThrows(IOException.class, () -> PassDocument.load(broken));
    }
}
