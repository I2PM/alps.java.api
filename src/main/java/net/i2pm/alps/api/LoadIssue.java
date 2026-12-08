package net.i2pm.alps.api;

import java.util.Objects;

/**
 * Something found while loading a document: an invalid IRI the library repaired (or refused in strict mode), or a
 * literal value that does not match its datatype. Issues are created by the library; later versions may add
 * information to them.
 */
public final class LoadIssue {

    /** What kind of issue it is. Later versions may add kinds. */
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

    private final Kind kind;
    private final int line;
    private final String original;
    private final String replacement;
    private final int occurrences;
    private final String detail;

    /** Used by the library; applications get issues from loading and should not rely on this constructor. */
    public LoadIssue(Kind kind, int line, String original, String replacement, int occurrences, String detail) {
        this.kind = Objects.requireNonNull(kind, "kind");
        this.line = line;
        this.original = Objects.requireNonNull(original, "original");
        this.replacement = Objects.requireNonNull(replacement, "replacement");
        this.occurrences = occurrences;
        this.detail = Objects.requireNonNull(detail, "detail");
    }

    /** Used by the library for an IRI issue (no detail). */
    public LoadIssue(Kind kind, int line, String original, String replacement, int occurrences) {
        this(kind, line, original, replacement, occurrences, "");
    }

    /** What kind of issue this is. */
    public Kind kind() {
        return kind;
    }

    /** The line of the first occurrence in the source (1-based), or 0 if unknown. */
    public int line() {
        return line;
    }

    /** The text as it was in the source: the IRI, or the literal's lexical form. */
    public String original() {
        return original;
    }

    /**
     * For {@link Kind#IRI_REPAIRED} the IRI used instead, for {@link Kind#IRI_INVALID} the IRI a repair would
     * produce; empty for {@link Kind#LITERAL_INVALID} (literals are never changed).
     */
    public String replacement() {
        return replacement;
    }

    /** How many times the same issue occurred in the source. */
    public int occurrences() {
        return occurrences;
    }

    /** Where the issue is, e.g. the datatype, property and element of an invalid literal; may be empty. */
    public String detail() {
        return detail;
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

    @Override
    public boolean equals(Object o) {
        return o instanceof LoadIssue other && kind == other.kind && line == other.line
                && original.equals(other.original) && replacement.equals(other.replacement)
                && occurrences == other.occurrences && detail.equals(other.detail);
    }

    @Override
    public int hashCode() {
        return Objects.hash(kind, line, original, replacement, occurrences, detail);
    }

    @Override
    public String toString() {
        return kind + ": " + message();
    }
}
