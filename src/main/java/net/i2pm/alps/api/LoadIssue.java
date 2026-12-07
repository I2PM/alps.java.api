package net.i2pm.alps.api;

/**
 * Something found while loading a document that the library worked around, e.g. an invalid IRI it repaired.
 *
 * @param kind        what kind of issue this is
 * @param line        the line of the first occurrence in the source (1-based), or 0 if unknown
 * @param original    the text as it was in the source
 * @param replacement the text the library used instead
 * @param occurrences how many times the same original text occurred in the source
 */
public record LoadIssue(Kind kind, int line, String original, String replacement, int occurrences) {

    public enum Kind {
        /** An invalid IRI was replaced by a valid, percent-encoded one. */
        IRI_REPAIRED,
        /** An invalid IRI was found (reported in strict mode, where nothing is repaired). */
        IRI_INVALID
    }

    /** A one-line description for logs and user messages. */
    public String message() {
        String where = line > 0 ? "line " + line + ": " : "";
        String times = occurrences > 1 ? " (" + occurrences + " occurrences)" : "";
        return switch (kind) {
            case IRI_REPAIRED -> where + "invalid IRI <" + original + "> repaired to <" + replacement + ">" + times;
            case IRI_INVALID -> where + "invalid IRI <" + original + ">" + times;
        };
    }
}
