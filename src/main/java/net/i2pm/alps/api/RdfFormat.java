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
    N_TRIPLES;

    /** Guesses the format from a file name's extension. */
    public static Optional<RdfFormat> fromFileName(Path file) {
        String name = file.getFileName().toString().toLowerCase(Locale.ROOT);
        if (name.endsWith(".owl") || name.endsWith(".rdf") || name.endsWith(".xml")) return Optional.of(RDF_XML);
        if (name.endsWith(".ttl")) return Optional.of(TURTLE);
        if (name.endsWith(".nt")) return Optional.of(N_TRIPLES);
        return Optional.empty();
    }
}
