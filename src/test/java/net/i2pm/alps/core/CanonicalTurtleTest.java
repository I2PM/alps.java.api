package net.i2pm.alps.core;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.RdfFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** The canonical Turtle form and the content hash (alps.conformance FORMAT.md, canonical.ttl). */
class CanonicalTurtleTest {

    static final String PREFIXES = """
            @prefix alps: <http://www.imi.kit.edu/abstract-pass-ont#> .
            @prefix owl: <http://www.w3.org/2002/07/owl#> .
            @prefix pass: <http://www.i2pm.net/standard-pass-ont#> .
            @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
            @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
            @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
            """;

    @TempDir
    Path dir;

    static PassDocument turtle(String text) throws IOException {
        return PassDocument.load(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), RdfFormat.TURTLE,
                "http://example.org/");
    }

    static String canonical(PassDocument doc) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out, RdfFormat.CANONICAL_TURTLE);
        return out.toString(StandardCharsets.UTF_8);
    }

    @Test
    void layoutPrefixesAndEscaping() throws IOException {
        PassDocument doc = turtle(PREFIXES + """
                @prefix : <http://example.org/m#> .
                :Model a pass:PASSProcessModel ; pass:hasModelComponentLabel "Order", "Bestellung"@de .
                :S pass:hasModelComponentComment "tab\\there \\"quoted\\" back\\\\slash\\nline\\u0001end" .
                :S <http://example.org/other#p> "1.0"^^xsd:decimal , "x"^^<http://example.org/dt> .
                :S pass:hasModelComponentID "a.b" ; rdfs:seeAlso <http://example.org/m#a.b> .
                """);
        assertEquals("""
                @prefix : <http://example.org/m#> .
                """ + PREFIXES + """

                :Model pass:hasModelComponentLabel "Bestellung"@de .
                :Model pass:hasModelComponentLabel "Order" .
                :Model a pass:PASSProcessModel .

                :S <http://example.org/other#p> "1.0"^^xsd:decimal .
                :S <http://example.org/other#p> "x"^^<http://example.org/dt> .
                :S pass:hasModelComponentComment "tab\\there \\"quoted\\" back\\\\slash\\nline\\u0001end" .
                :S pass:hasModelComponentID "a.b" .
                :S rdfs:seeAlso <http://example.org/m#a.b> .
                """, canonical(doc));
    }

    @Test
    void noDefaultPrefixWhenModelsDiffer() throws IOException {
        PassDocument doc = turtle(PREFIXES + """
                <http://example.org/a#M> a pass:PASSProcessModel .
                <http://example.org/b/M> a pass:PASSProcessModel .
                """);
        assertTrue(canonical(doc).startsWith(PREFIXES + "\n<http://example.org/a#M> a pass:PASSProcessModel .\n"));
    }

    @Test
    void stableAcrossFormatsAndReloads() throws IOException {
        PassDocument doc = turtle(PREFIXES + """
                <http://example.org/m#M> a pass:PASSProcessModel ; pass:contains <http://example.org/m#S> .
                <http://example.org/m#S> a pass:FullySpecifiedSubject ; pass:hasModelComponentLabel "Kunde"@de, "Customer"@en .
                <http://example.org/m#C> rdfs:subClassOf [ a owl:Restriction ; owl:onProperty <http://example.org/m#p> ;
                        owl:someValuesFrom [ a owl:Class ; owl:oneOf ( "a" "b" ) ] ] .
                """);
        String text = canonical(doc);
        String hash = doc.contentHash();
        assertEquals(CanonicalTurtle.sha256(text), hash);
        for (String name : List.of("m.ttl", "m.nt", "m.jsonld", "m.owl")) {
            doc.save(dir.resolve(name));
            PassDocument again = PassDocument.load(dir.resolve(name));
            assertEquals(text, canonical(again), name);
            assertEquals(hash, again.contentHash(), name);
        }
        doc.save(dir.resolve("c.ttl"), RdfFormat.CANONICAL_TURTLE);
        assertEquals(text, Files.readString(dir.resolve("c.ttl"), StandardCharsets.UTF_8));
        assertEquals(text, canonical(PassDocument.load(dir.resolve("c.ttl"))), "loading the canonical form changes nothing");
    }

    @Test
    void blankNodesGetNamesFromTheirContent() throws IOException {
        // Two identical restrictions on one class, each with a nested list: names must be distinct and consistent
        String text = PREFIXES + """
                <http://example.org/m#M> a pass:PASSProcessModel .
                <http://example.org/m#C> rdfs:subClassOf [ a owl:Restriction ; owl:onProperty <http://example.org/m#p> ;
                        owl:someValuesFrom [ a owl:Class ; owl:oneOf ( "a" "b" ) ] ] ,
                    [ a owl:Restriction ; owl:onProperty <http://example.org/m#p> ;
                        owl:someValuesFrom [ a owl:Class ; owl:oneOf ( "a" "b" ) ] ] ,
                    [ a owl:Restriction ; owl:onProperty <http://example.org/m#q> ] .
                """;
        String first = canonical(turtle(text));
        assertEquals(first, canonical(turtle(first)), "the canonical form of the canonical form is itself");
        assertTrue(first.lines().anyMatch(l -> l.matches(":C rdfs:subClassOf _:b[0-9a-f]{16}_2 \\.")), first);
        // Each blank node has exactly one name and appears as subject in one group
        long subjects = first.lines().filter(l -> l.startsWith("_:")).map(l -> l.substring(0, l.indexOf(' '))).distinct().count();
        assertEquals(3 + 2 + 2 * 2, subjects, first);   // 3 restrictions, 2 classes, 2 lists of 2 cells
        // Statement order in the input does not matter
        String reordered = PREFIXES + """
                <http://example.org/m#C> rdfs:subClassOf [ a owl:Restriction ; owl:onProperty <http://example.org/m#q> ] ,
                    [ owl:someValuesFrom [ owl:oneOf ( "a" "b" ) ; a owl:Class ] ; owl:onProperty <http://example.org/m#p> ; a owl:Restriction ] ,
                    [ a owl:Restriction ; owl:onProperty <http://example.org/m#p> ;
                        owl:someValuesFrom [ a owl:Class ; owl:oneOf ( "a" "b" ) ] ] .
                <http://example.org/m#M> a pass:PASSProcessModel .
                """;
        assertEquals(first, canonical(turtle(reordered)));
    }

    @Test
    void sharedBlankNodesAreRefused() throws IOException {
        PassDocument doc = turtle(PREFIXES + """
                _:x a owl:Restriction .
                <http://example.org/A> rdfs:subClassOf _:x .
                <http://example.org/B> rdfs:subClassOf _:x .
                """);
        assertThrows(IllegalArgumentException.class, doc::contentHash);
        IOException e = assertThrows(IOException.class, () -> canonical(doc));
        assertTrue(e.getMessage().contains("several statements"), e.getMessage());
        // Other formats still work
        assertDoesNotThrow(() -> doc.save(dir.resolve("ok.ttl")));
    }

    @Test
    void unpairedSurrogatesBecomeReplacementCharacters() throws IOException {
        PassDocument doc = turtle(PREFIXES + "<http://example.org/m#M> a pass:PASSProcessModel .\n");
        doc.processModels().get(0).setComment("pair \uD83D\uDE00 lone \uD800 end \uDC00");
        assertTrue(canonical(doc).contains("\"pair \uD83D\uDE00 lone \uFFFD end \uFFFD\""), canonical(doc));
    }

    @Test
    void languageTagsTurtleCannotWriteAreRefused() throws IOException {
        PassDocument doc = turtle(PREFIXES + "<http://example.org/m#M> a pass:PASSProcessModel .\n");
        doc.processModels().get(0).setLabel("x", "en-US");
        assertDoesNotThrow(doc::contentHash);
        doc.processModels().get(0).setLabel("y", "en_US");
        IllegalArgumentException e = assertThrows(IllegalArgumentException.class, doc::contentHash);
        assertTrue(e.getMessage().contains("\"en_US\""), e.getMessage());
    }

    @Test
    void anyChangeChangesTheHash() throws IOException {
        PassDocument doc = turtle(PREFIXES + "<http://example.org/m#M> a pass:PASSProcessModel .\n");
        String before = doc.contentHash();
        doc.processModels().get(0).setLabel("x", "en");
        assertNotEquals(before, doc.contentHash());
        doc.processModels().get(0).setLabel(null, "en");
        assertEquals(before, doc.contentHash());
    }
}
