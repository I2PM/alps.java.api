package net.i2pm.alps.api;

import net.i2pm.alps.core.GraphDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Loading files with invalid IRIs: repaired by default, refused in strict mode, always reported. */
class InvalidIriLoadingTest {

    @TempDir
    Path tempDir;

    Path fixture() throws IOException {
        Path file = tempDir.resolve("invalid iris.owl");
        try (InputStream in = getClass().getResourceAsStream("/models/invalid-iris.owl")) {
            Files.copy(in, file, StandardCopyOption.REPLACE_EXISTING);
        }
        return file;
    }

    @Test
    void repairsByDefaultAndReportsEachDistinctIri() throws IOException {
        PassDocument doc = PassDocument.load(fixture());

        Subject subject = doc.elementById("[Test]_Subject").flatMap(e -> e.as(Subject.class)).orElseThrow();
        assertEquals("http://example.org/models/SID%2018#%5BTest%5D_Subject", subject.iri());
        PassProcessModel model = doc.processModels().get(0);
        assertEquals(List.of(subject), model.subjects());
        assertEquals("http://example.org/models/SID%2018", doc.baseIri());
        assertEquals("http://example.org/models/valid#Untouched", doc.elementById("Untouched").orElseThrow().iri());

        List<LoadIssue> issues = doc.loadIssues();
        assertTrue(issues.stream().allMatch(i -> i.kind() == LoadIssue.Kind.IRI_REPAIRED));
        LoadIssue modelIri = issues.stream().filter(i -> i.original().endsWith("#[Test]_Model")).findFirst().orElseThrow();
        assertEquals("http://example.org/models/SID%2018#%5BTest%5D_Model", modelIri.replacement());
        assertEquals(22, modelIri.line());
        LoadIssue subjectIri = issues.stream().filter(i -> i.original().endsWith("#[Test]_Subject")).findFirst().orElseThrow();
        assertEquals(1, subjectIri.occurrences());
        LoadIssue namespace = issues.stream().filter(i -> i.original().equals("http://example.org/models/SID 18")).findFirst().orElseThrow();
        assertEquals(2, namespace.occurrences()); // xml:base and the ontology IRI
        assertTrue(issues.stream().anyMatch(i -> i.original().equals("http://example.org/models/SID 18#")));
    }

    @Test
    void literalAttributesAreNotTouched() throws IOException {
        GraphDocument doc = (GraphDocument) PassDocument.load(fixture());
        String literal = doc.rawModel().listObjectsOfProperty(doc.rawModel().createProperty("http://example.org/other#about"))
                .next().asLiteral().getString();
        assertEquals("a literal with spaces [kept]", literal);
    }

    @Test
    void repairIsStableAndSavedFilesAreClean() throws IOException {
        GraphDocument first = (GraphDocument) PassDocument.load(fixture());
        GraphDocument second = (GraphDocument) PassDocument.load(fixture());
        assertTrue(first.rawModel().isIsomorphicWith(second.rawModel()), "same input must give the same IRIs");

        Path saved = tempDir.resolve("saved.owl");
        first.save(saved, SaveOptions.defaults().linksAsStated());
        GraphDocument reloaded = (GraphDocument) PassDocument.load(saved, LoadOptions.defaults().strict());
        assertTrue(reloaded.loadIssues().isEmpty());
        assertTrue(first.rawModel().isIsomorphicWith(reloaded.rawModel()));
    }

    @Test
    void strictModeRefusesAndListsAllInvalidIris() throws IOException {
        Path file = fixture();
        IOException e = assertThrows(IOException.class, () -> PassDocument.load(file, LoadOptions.defaults().strict()));
        assertTrue(e.getMessage().contains("strict"), e.getMessage());
        assertTrue(e.getMessage().contains("line 22: invalid IRI <http://example.org/models/SID 18#[Test]_Model>"), e.getMessage());
        assertTrue(e.getMessage().contains("#[Test]_Subject"), e.getMessage());
    }

    @Test
    void listenerIsToldAboutEveryIssue() throws IOException {
        List<LoadIssue> heard = new ArrayList<>();
        PassDocument doc = PassDocument.load(fixture(), LoadOptions.defaults().onIssue(heard::add));
        assertEquals(doc.loadIssues(), heard);
        assertTrue(heard.size() >= 4);
    }

    @Test
    void cleanFilesHaveNoIssues() throws IOException {
        Path file = LoadFixtureTest.fixtureCopy(tempDir);
        Path owl = tempDir.resolve("clean.owl");
        PassDocument.load(file).save(owl);
        assertTrue(PassDocument.load(owl, LoadOptions.defaults().strict()).loadIssues().isEmpty());
    }
}
