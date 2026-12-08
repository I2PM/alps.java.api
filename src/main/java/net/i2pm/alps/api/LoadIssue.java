package net.i2pm.alps.api;

/**
 * Something found while loading a document: an invalid IRI the library repaired (or refused in strict mode), or a
 * literal value that does not match its datatype.
 *
 * @param kind        what kind of issue this is
 * @param line        the line of the first occurrence in the source (1-based), or 0 if unknown
 * @param original    the text as it was in the source: the IRI, or the literal's lexical form
 * @param replacement for {@link Kind#IRI_REPAIRED} the IRI used instead, for {@link Kind#IRI_INVALID} the IRI a
 *                    repair would produce; empty for {@link Kind#LITERAL_INVALID} (literals are never changed)
 * @param occurrences how many times the same issue occurred in the source
 * @param detail      where the issue is, e.g. the datatype, property and element of an invalid literal; may be empty
 */
public record LoadIssue(Kind kind, int line, String original, String replacement, int occurrences, String detail) {

    public enum Kind {
        /** An invalid IRI was replaced by a valid, percent-encoded one. */
        IRI_REPAIRED,
        /** An invalid IRI was found (reported in strict mode, where nothing is repaired). */
        IRI_INVALID,
        /**
         * A literal does not match its datatype, e.g. {@code "P1DT"^^xsd:dayTimeDuration}. The value is kept
         * unchanged; it is only reported, because applications that compute with it would fail.
         */
        LITERAL_INVALID
    }

    /** An IRI issue (no detail). */
    public LoadIssue(Kind kind, int line, String original, String replacement, int occurrences) {
        this(kind, line, original, replacement, occurrences, "");
    }

    /** A one-line description for logs and user messages. */
    public String message() {
        String where = line > 0 ? "line " + line + ": " : "";
        String times = occurrences > 1 ? " (" + occurrences + " occurrences)" : "";
        String about = detail.isEmpty() ? "" : " " + detail;
        return switch (kind) {
            case IRI_REPAIRED -> where + "invalid IRI <" + original + "> repaired to <" + replacement + ">" + times;
            case IRI_INVALID -> where + "invalid IRI <" + original + ">" + times;
            case LITERAL_INVALID -> where + "invalid value \"" + original + "\"" + about + times;
        };
    }
}
