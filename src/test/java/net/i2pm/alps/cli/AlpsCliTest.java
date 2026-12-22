package net.i2pm.alps.cli;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.RdfFormat;
import net.i2pm.alps.api.Subject;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.*;

class AlpsCliTest {

    @TempDir
    Path dir;

    record Result(int code, String out, String err) {
    }

    static Result run(String... args) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        ByteArrayOutputStream err = new ByteArrayOutputStream();
        int code = AlpsCli.run(args, new PrintStream(out, true, StandardCharsets.UTF_8),
                new PrintStream(err, true, StandardCharsets.UTF_8));
        return new Result(code, out.toString(StandardCharsets.UTF_8), err.toString(StandardCharsets.UTF_8));
    }

    @Test
    void convertsAndHashes() throws Exception {
        Path owl = dir.resolve("m.owl");
        PassDocument doc = PassDocument.create("http://example.org/m");
        doc.createProcessModel("M").createLayer("L").createSubject("S").setLabel("Customer", "en");
        doc.save(owl);

        Path ttl = dir.resolve("m.ttl");
        assertEquals(0, run("convert", owl.toString(), ttl.toString(), "--format", "canonical").code());
        String canonical = Files.readString(ttl, StandardCharsets.UTF_8);
        assertTrue(canonical.startsWith("@prefix : <http://example.org/m#> ."), canonical);
        assertEquals(canonical, run("convert", owl.toString(), "-", "--format", "canonical").out());

        Path jsonld = dir.resolve("back.jsonld");
        assertEquals(0, run("convert", ttl.toString(), jsonld.toString()).code());
        Result hash = run("hash", owl.toString(), jsonld.toString());
        assertEquals(0, hash.code());
        String[] lines = hash.out().strip().split("\\R");
        assertEquals(doc.contentHash() + "  " + owl, lines[0]);
        assertEquals(doc.contentHash() + "  " + jsonld, lines[1], "same model, same hash");
    }

    @Test
    void mergesAsAGitMergeDriver() throws Exception {
        PassDocument base = PassDocument.create("http://example.org/m");
        Subject s = base.createProcessModel("M").createLayer("L").createSubject("S");
        s.setLabel("Customer", "en");
        // git's temporary files have no extension: --path tells the format
        Path b = dir.resolve("b"), o = dir.resolve("o"), t = dir.resolve("t");
        base.save(b, RdfFormat.CANONICAL_TURTLE);
        s.setLabel("Client", "en");
        base.save(o, RdfFormat.CANONICAL_TURTLE);
        s.setLabel("Customer", "en");
        s.setLabel("Kunde", "de");
        base.save(t, RdfFormat.CANONICAL_TURTLE);

        Result clean = run("merge", b.toString(), o.toString(), t.toString(), "--path", "model.ttl");
        assertEquals(0, clean.code(), clean.err());
        PassDocument merged = PassDocument.load(new java.io.ByteArrayInputStream(Files.readAllBytes(o)),
                RdfFormat.TURTLE, "http://example.org/m");
        assertEquals(java.util.Map.of("de", "Kunde", "en", "Client"),
                merged.elementById("S", Subject.class).orElseThrow().labels());
        assertTrue(Files.readString(o, StandardCharsets.UTF_8).startsWith("@prefix : "), "canonical Turtle for .ttl");

        // a conflict: exit code 1, the file still written, the conflict on stderr and as a comment
        s.setLabel("Buyer", "en");
        base.save(t, RdfFormat.CANONICAL_TURTLE);
        Path out = dir.resolve("merged.ttl");
        Result conflict = run("merge", b.toString(), o.toString(), t.toString(), "--path", "model.ttl", "--output", out.toString());
        assertEquals(1, conflict.code());
        assertTrue(conflict.err().startsWith("Conflict: VALUE <http://example.org/m#S>"), conflict.err());
        assertTrue(Files.readString(out, StandardCharsets.UTF_8).startsWith("# merge conflict: VALUE "));

        // an empty base (added on both sides)
        Files.write(b, new byte[0]);
        assertEquals(1, run("merge", b.toString(), o.toString(), t.toString(), "--path", "model.ttl",
                "--output", out.toString()).code(), "Client and Buyer, both added: a conflict");
        assertEquals(2, run("merge", b.toString(), o.toString()).code());
    }

    @Test
    void reportsWrongCallsAndMissingFiles() {
        assertEquals(2, run().code());
        assertEquals(2, run("convert", "only-one").code());
        assertEquals(2, run("convert", "a.owl", "-").code(), "the console needs a format");
        assertEquals(2, run("convert", "a.owl", "b.xyz").code());
        assertEquals(2, run("frobnicate").code());
        Result missing = run("hash", dir.resolve("missing.owl").toString());
        assertEquals(1, missing.code());
        assertTrue(missing.err().startsWith("Error: "), missing.err());
        assertEquals(0, run("--help").code());
    }
}
