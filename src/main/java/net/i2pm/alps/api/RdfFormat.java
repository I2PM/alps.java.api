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
    JSON_LD,
    /**
     * Turtle in the canonical form shared by all PASS libraries: one statement per line, sorted, with fixed prefixes,
     * so that every library writes the same text for the same model and git can diff and merge it line by line.
     * Reading it is reading Turtle. No file extension selects it; name it when saving.
     */
    CANONICAL_TURTLE;

    /** Guesses the format from a file name's extension alone. Loading also looks at the content. */
    public static Optional<RdfFormat> fromFileName(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".owl") || name.endsWith(".rdf") || name.endsWith(".xml")) return Optional.of(RDF_XML);
        if (name.endsWith(".ttl")) return Optional.of(TURTLE);
        if (name.endsWith(".nt")) return Optional.of(N_TRIPLES);
        if (name.endsWith(".jsonld") || name.endsWith(".json")) return Optional.of(JSON_LD);
        return Optional.empty();
    }
}
