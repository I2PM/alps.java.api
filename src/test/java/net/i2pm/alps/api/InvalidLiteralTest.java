package net.i2pm.alps.api;

import net.i2pm.alps.core.GraphDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Literals that do not match their datatype are kept unchanged and reported as load issues. */
class InvalidLiteralTest {

    @TempDir
    Path tempDir;

    Path fixture() throws IOException {
        Path file = tempDir.resolve("invalid literals.ttl");
        try (InputStream in = getClass().getResourceAsStream("/models/invalid-literals.ttl")) {
            Files.copy(in, file);
        }
        return file;
    }

    static LoadIssue issueFor(PassDocument doc, String value) {
        return doc.loadIssues().stream().filter(i -> i.original().equals(value)).findFirst()
                .orElseThrow(() -> new AssertionError("no issue for " + value + " in " + doc.loadIssues()));
    }

    @Test
    void invalidValuesAreReportedOncePerDistinctValue() throws IOException {
        PassDocument doc = PassDocument.load(fixture());
        List<LoadIssue> issues = doc.loadIssues();
        assertEquals(3, issues.size(), issues::toString);
        assertTrue(issues.stream().allMatch(i -> i.kind() == LoadIssue.Kind.LITERAL_INVALID));

        LoadIssue p1dt = issueFor(doc, "P1DT");
        assertEquals(2, p1dt.occurrences());
        assertEquals(14, p1dt.line());
        assertEquals("", p1dt.replacement());
        assertTrue(p1dt.detail().contains("xsd:dayTimeDuration"), p1dt.detail());
        assertTrue(p1dt.detail().contains("hasSimpleSimDurationMeanValue"), p1dt.detail());
        assertTrue(p1dt.message().startsWith("line 14: invalid value \"P1DT\" for xsd:dayTimeDuration"), p1dt.message());

        assertEquals(20, issueFor(doc, "PT2H24M1,27897692436818E-12S").line());
        assertTrue(issueFor(doc, "many").detail().contains("xsd:nonNegativeInteger"));
    }

    @Test
    void valuesAreKeptAndTheApiStaysUsable() throws IOException {
        PassDocument doc = PassDocument.load(fixture());
        Subject s1 = doc.elementById("S1").flatMap(e -> e.as(Subject.class)).orElseThrow();
        Subject s2 = doc.elementById("S2").flatMap(e -> e.as(Subject.class)).orElseThrow();
        assertTrue(s1.maximumInstances().isEmpty(), "\"many\" is not a number");
        assertEquals(3, s2.maximumInstances().orElseThrow());

        Path saved = tempDir.resolve("saved.owl");
        doc.save(saved, SaveOptions.defaults().linksAsStated());
        GraphDocument reloaded = (GraphDocument) PassDocument.load(saved);
        assertTrue(((GraphDocument) doc).rawModel().isIsomorphicWith(reloaded.rawModel()), "values must survive unchanged");
        assertEquals(3, reloaded.loadIssues().size());
        assertTrue(reloaded.loadIssues().stream().allMatch(i -> i.line() > 0), "RDF/XML gives line numbers too");
    }

    @Test
    void strictModeStillLoads() throws IOException {
        PassDocument doc = PassDocument.load(fixture(), LoadOptions.defaults().strict());
        assertEquals(3, doc.loadIssues().size());
    }

    @Test
    void cleanModelsHaveNoLiteralIssues() throws IOException {
        PassDocument doc = PassDocument.load(LoadFixtureTest.fixtureCopy(tempDir));
        assertTrue(doc.loadIssues().isEmpty(), () -> doc.loadIssues().toString());
    }
}
