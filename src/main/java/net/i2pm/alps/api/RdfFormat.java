package net.i2pm.alps.api;

import java.nio.file.Path;
import java.util.Locale;
import java.util.Optional;

/** RDF serializations the library reads and writes. */
public enum RdfFormat {
    /** RDF/XML, the format of OWL files written by Protégé and the PASS tools ({@code .owl}, {@code .rdf}, {@code .xml}). */
    RDF_XML,
    /** Turtle ({@code .ttl}). */
    TURTLE,
    /** N-Triples ({@code .nt}). */
    N_TRIPLES,
    /** JSON-LD ({@code .jsonld}, {@code .json}); Protégé can also write it into {@code .owl} files. */
    JSON_LD;

    /** Guesses the format from a file name's extension alone. Used for saving. */
    public static Optional<RdfFormat> fromFileName(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".owl") || name.endsWith(".rdf") || name.endsWith(".xml")) return Optional.of(RDF_XML);
        if (name.endsWith(".ttl")) return Optional.of(TURTLE);
        if (name.endsWith(".nt")) return Optional.of(N_TRIPLES);
        if (name.endsWith(".jsonld") || name.endsWith(".json")) return Optional.of(JSON_LD);
        return Optional.empty();
    }

    /**
     * Determines the format of a file from its name and its first bytes. Used for loading.
     * <p>
     * Turtle and N-Triples are recognized by extension only (they may start with {@code <} like XML). For every
     * other file the content decides: {@code <} means RDF/XML, {@code [} or <code>{</code> means JSON-LD. So an
     * {@code .owl} file that Protégé saved as JSON-LD is read correctly.
     */
    public static Optional<RdfFormat> detect(Path file, byte[] content) {
        Optional<RdfFormat> byName = fromFileName(file);
        if (byName.isPresent() && (byName.get() == TURTLE || byName.get() == N_TRIPLES)) return byName;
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
            if (b == '<') return Optional.of(RDF_XML);
            if (b == '[' || b == '{') return Optional.of(JSON_LD);
            return Optional.empty();
        }
        return Optional.empty();
    }
}
