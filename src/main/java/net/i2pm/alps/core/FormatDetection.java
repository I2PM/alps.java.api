package net.i2pm.alps.core;

import net.i2pm.alps.api.RdfFormat;

import java.nio.file.Path;
import java.util.Optional;

/** Finds the format of a file to load. */
final class FormatDetection {

    private FormatDetection() { }

    /**
     * Determines the format of a file from its name and its first bytes. Used for loading.
     * <p>
     * Turtle and N-Triples are recognized by extension only (they may start with {@code <} like XML). For every
     * other file the content decides: {@code <} means RDF/XML, {@code [} or <code>{</code> means JSON-LD. So an
     * {@code .owl} file that Protégé saved as JSON-LD is read correctly.
     */
    static Optional<RdfFormat> detect(Path file, byte[] content) {
        Optional<RdfFormat> byName = RdfFormat.fromFileName(file);
        if (byName.isPresent() && (byName.get() == RdfFormat.TURTLE || byName.get() == RdfFormat.N_TRIPLES)) return byName;
        Optional<RdfFormat> byContent = fromContent(content);
        return byContent.isPresent() ? byContent : byName;
    }

    /** {@code <} at the start (after a byte order mark and whitespace) means RDF/XML, {@code [} or <code>{</code> JSON-LD. */
    static Optional<RdfFormat> fromContent(byte[] content) {
        int i = 0;
        if (content.length >= 3 && (content[0] & 0xFF) == 0xEF && (content[1] & 0xFF) == 0xBB && (content[2] & 0xFF) == 0xBF) {
            i = 3;
        }
        // UTF-16 files: skip the byte order mark and the zero bytes
        while (i < content.length) {
            int b = content[i] & 0xFF;
            if (b == 0 || b == 0xFE || b == 0xFF || Character.isWhitespace(b)) {
                i++;
                continue;
            }
            if (b == '<') return Optional.of(RdfFormat.RDF_XML);
            if (b == '[' || b == '{') return Optional.of(RdfFormat.JSON_LD);
            return Optional.empty();
        }
        return Optional.empty();
    }
}
