package net.i2pm.alps.core;

import net.i2pm.alps.api.ConcurrentChangeException;
import net.i2pm.alps.api.ModelLocation;
import net.i2pm.alps.api.RdfFormat;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;

/** A model in a file; its revision is the SHA-256 of the file's bytes. */
public record FileLocation(Path path, RdfFormat chosenFormat) implements ModelLocation {

    @Override
    public String name() {
        return path.toString();
    }

    @Override
    public RdfFormat format() throws IOException {
        if (chosenFormat != null) return chosenFormat;
        RdfFormat byName = RdfFormat.fromFileName(path).orElseThrow(() ->
                new IOException("Cannot tell the RDF format from the file name: " + path));
        return byName == RdfFormat.TURTLE ? RdfFormat.CANONICAL_TURTLE : byName;
    }

    @Override
    public Stored read() throws IOException {
        byte[] content = Files.readAllBytes(path);
        // A chosen format is the file's format, whatever its name; only RDF/XML and JSON-LD are told apart by content.
        RdfFormat format;
        if (chosenFormat == null) format = FormatDetection.detect(path, content).orElse(null);
        else if (chosenFormat == RdfFormat.RDF_XML || chosenFormat == RdfFormat.JSON_LD) {
            format = FormatDetection.fromContent(content).orElse(chosenFormat);
        } else format = chosenFormat;
        if (format == null) throw new IOException("Cannot tell the RDF format from the file name: " + path);
        return new Stored(content, format, path.toUri().toString(), CanonicalTurtle.sha256(content));
    }

    /**
     * Compares and writes in two steps: a change by another program in the moment between them is not noticed.
     */
    @Override
    public String write(byte[] content, String expectedRevision) throws IOException {
        if (expectedRevision != null) {
            String current;
            try {
                current = CanonicalTurtle.sha256(Files.readAllBytes(path));
            } catch (NoSuchFileException deleted) {
                current = null;
            }
            if (!expectedRevision.equals(current)) throw new ConcurrentChangeException(name());
        }
        Files.write(path, content);
        return CanonicalTurtle.sha256(content);
    }

    @Override
    public String toString() {
        return name();
    }
}
