package net.i2pm.alps.api;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/** Opening a model from a location and saving it back (alps.conformance design/remote-storage.md, section 4). */
class ModelLocationTest {

    @TempDir
    Path dir;
    Path file;

    @BeforeEach
    void model() throws IOException {
        file = dir.resolve("model.ttl");
        PassDocument doc = PassDocument.create("http://example.org/m");
        Subject customer = doc.createProcessModel("M").createLayer("L").createSubject("Customer");
        customer.setLabel("Customer", "en");
        doc.saveAs(ModelLocation.file(file));
    }

    static Subject customer(PassDocument doc) {
        return doc.elementById("Customer", Subject.class).orElseThrow();
    }

    @Test
    void opensEditsAndSavesBack() throws IOException {
        PassDocument doc = PassDocument.open(file.toString());
        assertEquals(file.toString(), doc.location().orElseThrow().name());
        assertFalse(doc.hasUnsavedChanges());
        customer(doc).setLabel("Client", "en");
        assertTrue(doc.hasUnsavedChanges());
        doc.save();
        assertFalse(doc.hasUnsavedChanges());
        customer(doc).setLabel("Kunde", "de");
        doc.save();   // a second save knows its own first one
        PassDocument again = PassDocument.open(file.toUri().toString());
        assertEquals("Client", customer(again).label().orElseThrow());
        assertEquals("Kunde", customer(again).labels().get("de"));
        assertTrue(Files.readString(file).startsWith("@prefix : <http://example.org/m#> ."), ".ttl is canonical Turtle");
    }

    @Test
    void savingWithoutChangesLeavesTheFileAlone() throws IOException {
        // Written by another tool: not the text this library would write
        String foreign = "# a comment\n" + Files.readString(file);
        Files.writeString(file, foreign);
        PassDocument doc = PassDocument.open(file.toString());
        doc.validate();
        doc.save();
        assertEquals(foreign, Files.readString(file));
        // Not even a change by someone else is a problem then
        Files.writeString(file, foreign + "# more\n");
        doc.save();
        assertEquals(foreign + "# more\n", Files.readString(file));
    }

    @Test
    void neverOverwritesTheChangesOfOthers() throws IOException {
        PassDocument mine = PassDocument.open(file.toString());
        PassDocument other = PassDocument.open(file.toString());
        customer(other).setLabel("Kunde", "de");
        other.save();
        String stored = Files.readString(file);

        customer(mine).setLabel("Client", "en");
        assertThrows(ConcurrentChangeException.class, mine::save);
        assertEquals(stored, Files.readString(file), "nothing written");
        assertTrue(mine.hasUnsavedChanges());

        // Merge both, and save the result
        PassMerge.Result r = mine.mergeWithStored();
        assertTrue(r.clean(), r.conflicts().toString());
        assertEquals("Customer", customer(PassDocument.load(file)).label().orElseThrow(), "merging does not save");
        assertTrue(r.merged().hasUnsavedChanges());
        r.merged().save();
        PassDocument again = PassDocument.open(file.toString());
        assertEquals("Client", customer(again).labels().get("en"));
        assertEquals("Kunde", customer(again).labels().get("de"));
        assertThrows(ConcurrentChangeException.class, mine::save, "mine itself still has the old base");
    }

    @Test
    void theBaseOfAMergeIsTheLastSavedState() throws IOException {
        PassDocument mine = PassDocument.open(file.toString());
        customer(mine).setLabel("Client", "en");
        mine.save();
        PassDocument other = PassDocument.open(file.toString());
        customer(other).setLabel("Buyer", "en");
        other.save();
        customer(mine).setLabel("Kunde", "de");
        PassMerge.Result r = mine.mergeWithStored();
        assertTrue(r.clean(), r.conflicts().toString());
        assertEquals("Buyer", customer(r.merged()).labels().get("en"), "mine changed the English label before its last save");
    }

    @Test
    void collidingChangesAreReported() throws IOException {
        PassDocument mine = PassDocument.open(file.toString());
        PassDocument other = PassDocument.open(file.toString());
        customer(other).setLabel("Buyer", "en");
        other.save();
        customer(mine).setLabel("Client", "en");
        List<PassMerge.Conflict> conflicts = mine.mergeWithStored().conflicts();
        assertEquals(1, conflicts.size(), conflicts.toString());
        assertTrue(conflicts.get(0).text().endsWith("| ours: \"Client\"@en | theirs: \"Buyer\"@en"), conflicts.toString());
        // Or overwrite on purpose
        mine.saveAs(mine.location().orElseThrow());
        assertEquals("Client", customer(PassDocument.load(file)).label().orElseThrow());
    }

    @Test
    void aDeletedModelIsAChangeToo() throws IOException {
        PassDocument doc = PassDocument.open(file.toString());
        customer(doc).setLabel("Client", "en");
        Files.delete(file);
        assertThrows(ConcurrentChangeException.class, doc::save);
        assertThrows(NoSuchFileException.class, doc::mergeWithStored);
        assertFalse(Files.exists(file));
        doc.saveAs(doc.location().orElseThrow());
        assertTrue(Files.exists(file));
        assertThrows(NoSuchFileException.class, () -> PassDocument.open(dir.resolve("missing.ttl").toString()));
    }

    @Test
    void saveAsMovesTheDocument() throws IOException {
        PassDocument doc = PassDocument.open(file.toString());
        Path owl = dir.resolve("model.owl");
        doc.saveAs(ModelLocation.file(owl));
        assertEquals(owl.toString(), doc.location().orElseThrow().name());
        String before = Files.readString(file);
        customer(doc).setLabel("Client", "en");
        doc.save();
        assertEquals(before, Files.readString(file));
        assertTrue(Files.readString(owl).contains("Client"));
        // A named format wins over the extension, also for files without one
        Path plain = dir.resolve("model");
        doc.saveAs(ModelLocation.file(plain, RdfFormat.N_TRIPLES));
        assertEquals(doc.contentHash(), PassDocument.open(ModelLocation.file(plain, RdfFormat.N_TRIPLES)).contentHash());
        ModelLocation odd = ModelLocation.file(dir.resolve("turtle.owl"), RdfFormat.TURTLE);
        doc.saveAs(odd);
        assertEquals(doc.contentHash(), PassDocument.open(odd).contentHash(), "read as it was written");
        doc.saveAs(ModelLocation.file(plain, RdfFormat.N_TRIPLES));
        assertThrows(IOException.class, () -> doc.saveAs(ModelLocation.file(dir.resolve("other"))));
        assertEquals(plain.toString(), doc.location().orElseThrow().name(), "a failed saveAs changes nothing");
    }

    @Test
    void documentsWithoutLocation() throws IOException {
        for (PassDocument doc : List.of(PassDocument.create("http://example.org/m"), PassDocument.load(file))) {
            assertTrue(doc.location().isEmpty());
            assertTrue(doc.hasUnsavedChanges());
            assertThrows(IllegalStateException.class, doc::save);
            assertThrows(IllegalStateException.class, doc::mergeWithStored);
        }
        PassDocument opened = PassDocument.open(file.toString());
        customer(opened).setLabel("Client", "en");
        opened.save(dir.resolve("copy.ttl"));
        assertTrue(opened.hasUnsavedChanges(), "save(path) writes a copy; the document stays where it was");
        assertThrows(IllegalArgumentException.class, () -> ModelLocation.of("https://example.org/model"));
    }

    @Test
    void validationCanRefuseSaving() throws IOException {
        PassDocument doc = PassDocument.open(file.toString());
        doc.setValidationOptions(ValidationOptions.defaults().rejectSaveWithErrors());
        String before = Files.readString(file);
        SubjectBehavior sbd = customer(doc).createBaseBehavior("SBD");
        State send = sbd.createState("Send", State.Kind.SEND);
        send.setEndState(true);   // a send state must not be an end state
        assertThrows(IOException.class, doc::save);
        assertEquals(before, Files.readString(file));
        assertTrue(doc.hasUnsavedChanges());
        send.setEndState(false);
    }

    @Test
    void strictHandlingIsKeptForMerges() throws IOException {
        // Loaded strictly, then given a location: a merge refuses invalid IRIs of the stored model as well
        PassDocument doc = PassDocument.load(file, LoadOptions.defaults().strict());
        Path owl = dir.resolve("model.owl");
        doc.saveAs(ModelLocation.file(owl));
        Files.writeString(owl, Files.readString(owl).replace("#Customer\"", "#My Customer\""));
        assertThrows(IOException.class, doc::mergeWithStored);
        assertDoesNotThrow(() -> PassDocument.open(owl.toString()), "repaired by default");
    }

    @Test
    void aStorageWithoutRevisionsIsRefused() throws IOException {
        byte[] content = Files.readAllBytes(file);
        for (String revision : new String[] {null, ""}) {
            ModelLocation careless = new ModelLocation() {
                @Override
                public String name() {
                    return "careless";
                }

                @Override
                public RdfFormat format() {
                    return RdfFormat.TURTLE;
                }

                @Override
                public Stored read() {
                    return new Stored(content, RdfFormat.TURTLE, "http://example.org/m", revision);
                }

                @Override
                public String write(byte[] bytes, String expectedRevision) {
                    return revision;
                }
            };
            assertThrows(IllegalStateException.class, () -> PassDocument.open(careless));
            PassDocument doc = PassDocument.open(file.toString());
            assertThrows(IllegalStateException.class, () -> doc.saveAs(careless));
            assertEquals(file.toString(), doc.location().orElseThrow().name());
        }
    }

    @Test
    void ownKindsOfStorage() throws IOException {
        // A program's own storage: here a variable with a counter
        class Memory implements ModelLocation {
            byte[] content;
            int version = 1;

            @Override
            public String name() {
                return "memory";
            }

            @Override
            public RdfFormat format() {
                return RdfFormat.JSON_LD;
            }

            @Override
            public Stored read() {
                return new Stored(content, RdfFormat.JSON_LD, "http://example.org/m", "v" + version);
            }

            @Override
            public String write(byte[] bytes, String expected) throws IOException {
                if (expected != null && !expected.equals("v" + version)) throw new ConcurrentChangeException(name());
                content = bytes;
                return "v" + ++version;
            }
        }
        Memory memory = new Memory();
        PassDocument doc = PassDocument.open(file.toString());
        String hash = doc.contentHash();
        doc.saveAs(memory);
        assertTrue(new String(memory.content, StandardCharsets.UTF_8).strip().startsWith("{"));
        PassDocument a = PassDocument.open(memory);
        assertEquals(hash, a.contentHash(), "the same model, wherever it is stored");
        customer(a).setLabel("Client", "en");
        a.save();
        customer(doc).setLabel("Kunde", "de");
        assertThrows(ConcurrentChangeException.class, doc::save);
        PassDocument merged = doc.mergeWithStored().merged();
        merged.save();
        assertEquals("Client", customer(PassDocument.open(memory)).labels().get("en"));
        assertEquals("Kunde", customer(PassDocument.open(memory)).labels().get("de"));
    }
}
