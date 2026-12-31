package net.i2pm.alps.api;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Elements with two unrelated types, properties with several values, and unusual numbers: the rules of FORMAT.md. */
class FaultyElementsTest {

    private static final String PASS = "http://www.i2pm.net/standard-pass-ont#";

    private static PassDocument load(String statements) throws IOException {
        String text = """
                @prefix : <http://example.org/faulty#> .
                @prefix alps: <http://www.imi.kit.edu/abstract-pass-ont#> .
                @prefix pass: <http://www.i2pm.net/standard-pass-ont#> .
                @prefix xsd: <http://www.w3.org/2001/XMLSchema#> .
                """ + statements;
        return PassDocument.load(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), RdfFormat.TURTLE,
                "http://example.org/faulty");
    }

    private static OptionalInt priority(String values) throws IOException {
        return load(":L a alps:ModelLayer ; pass:hasPriorityNumber " + values + " .")
                .elements(ModelLayer.class).get(0).priority();
    }

    @Test
    void containersWinOverTheirContents() throws IOException {
        PassDocument doc = load("""
                :M a pass:DoState, pass:PASSProcessModel .
                :B a pass:DoState, pass:SubjectBaseBehavior .
                :S a pass:DoTransition, pass:DoState .
                """);
        assertEquals(1, doc.processModels().size());
        assertEquals("http://example.org/faulty#B", doc.elements(SubjectBehavior.class).get(0).iri());
        assertEquals(List.of("http://example.org/faulty#S"), doc.elements(State.class).stream().map(PassElement::iri).toList());
        assertTrue(doc.elements(Transition.class).isEmpty());
    }

    @Test
    void onlyLiteralsCountAndTheSmallestTextWins() throws IOException {
        for (String values : List.of("\"5\", :x", ":x, \"5\"", "[], \"5\"", "\"5\", \"abc\"", "\"abc\", \"5\"")) {
            assertEquals(OptionalInt.of(5), priority(values), values);
        }
        assertEquals(OptionalInt.of(10), priority("\"10\", \"9\""));
        assertEquals(OptionalInt.of(10), priority("\"9\", \"10\""));
        assertEquals(OptionalInt.empty(), priority(":x"));

        PassElement state = load(":S a pass:DoState ; pass:hasModelComponentID \"b\", :x, \"a\", \"c\" .")
                .elements(PassElement.class).get(0);
        assertEquals(Optional.of("a"), state.id());
        assertEquals(List.of("a", "b", "c"), state.values(PASS + "hasModelComponentID"));
        assertEquals(List.of("a", "b", "c"), state.literals().get(PASS + "hasModelComponentID"));
    }

    @Test
    void numbersAreWholeNumbersInPlainDigits() throws IOException {
        assertEquals(OptionalInt.of(7), priority("\"+7\""));
        assertEquals(OptionalInt.of(-3), priority("\"-3\"^^xsd:integer"));
        assertEquals(OptionalInt.of(5), priority("\"\\u00A0 5\\n\""));
        assertEquals(OptionalInt.of(5), priority("\"0000000000000000005\""));
        assertEquals(OptionalInt.of(Integer.MAX_VALUE), priority("\"2147483647\"^^xsd:integer"));
        for (String value : List.of("\"2147483648\"^^xsd:integer", "\"99999999999\"^^xsd:integer", "\"1.0\"^^xsd:decimal",
                "\"3.7\"^^xsd:double", "\"1_000\"", "\"\\u0665\"", "\"\"", "\"true\"^^xsd:boolean")) {
            assertEquals(OptionalInt.empty(), priority(value), value);
        }
    }
}
