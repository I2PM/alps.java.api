package net.i2pm.alps.api;

import java.util.Objects;

/**
 * How a document is saved. Immutable; start from {@link #defaults()} and change what you need.
 * <p>
 * Example: {@code doc.save(file, SaveOptions.defaults().linksAsStated())}
 */
public final class SaveOptions {

    /** Which directions of a link are written, for links whose property has an inverse in the ontologies. */
    public enum Links {
        /**
         * Both directions: for {@code t hasSourceState s} the file also gets {@code s hasOutgoingTransition t},
         * and so on for every {@code owl:inverseOf} pair (including inverses of super-properties, so {@code
         * containsBehavior} also gives {@code belongsTo}). Tools and scripts that do not apply the ontology then
         * find every link from either end. Inferred types are not written.
         */
        BOTH_DIRECTIONS,
        /** Exactly the statements the document holds: a loaded file saved unchanged is written back unchanged. */
        AS_STATED
    }

    private static final SaveOptions DEFAULTS = new SaveOptions(Links.BOTH_DIRECTIONS);

    private final Links links;

    private SaveOptions(Links links) {
        this.links = Objects.requireNonNull(links, "links");
    }

    /** Write links in both directions. */
    public static SaveOptions defaults() {
        return DEFAULTS;
    }

    /** These options, but writing only the statements the document holds. */
    public SaveOptions linksAsStated() {
        return new SaveOptions(Links.AS_STATED);
    }

    /** These options, writing links in both directions. */
    public SaveOptions linksInBothDirections() {
        return new SaveOptions(Links.BOTH_DIRECTIONS);
    }

    /** Which directions of links between elements are written. */
    public Links links() {
        return links;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof SaveOptions other && links == other.links;
    }

    @Override
    public int hashCode() {
        return links.hashCode();
    }

    @Override
    public String toString() {
        return "SaveOptions[links=" + links + "]";
    }
}
