package net.i2pm.alps.api;

import java.util.Objects;

/**
 * How a document is saved.
 * <p>
 * Example: {@code doc.save(file, SaveOptions.defaults().linksAsStated())}
 *
 * @param links which directions of links between elements are written
 */
public record SaveOptions(Links links) {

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

    public SaveOptions {
        Objects.requireNonNull(links, "links");
    }

    /** Write links in both directions. */
    public static SaveOptions defaults() {
        return new SaveOptions(Links.BOTH_DIRECTIONS);
    }

    /** These options, but writing only the statements the document holds. */
    public SaveOptions linksAsStated() {
        return new SaveOptions(Links.AS_STATED);
    }
}
