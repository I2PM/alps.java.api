package net.i2pm.alps.api;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * How a document is loaded.
 * <p>
 * Example: {@code PassDocument.load(file, LoadOptions.defaults().onIssue(issue -> log.warn(issue.message())))}
 *
 * @param iriHandling   what to do with IRIs that are not valid
 * @param issueListener called for every {@link LoadIssue} while loading; the issues are also available afterwards
 *                      through {@link PassDocument#loadIssues()}
 */
public record LoadOptions(IriHandling iriHandling, Consumer<LoadIssue> issueListener) {

    /** What to do with IRIs that are not valid, such as {@code ...#[Test]_Model} or {@code .../SID 18}. */
    public enum IriHandling {
        /**
         * Percent-encode the characters that make an IRI invalid ({@code ' '} becomes {@code %20},
         * {@code [} becomes {@code %5B}, ...). Valid IRIs are never changed, and the same invalid IRI is always
         * repaired the same way, so repaired IRIs are stable across loads. Saving writes the repaired IRIs.
         * Each repaired IRI is reported as a {@link LoadIssue}.
         */
        REPAIR,
        /** Refuse to load a document with invalid IRIs; the exception lists all of them with their line numbers. */
        STRICT
    }

    public LoadOptions {
        Objects.requireNonNull(iriHandling, "iriHandling");
        Objects.requireNonNull(issueListener, "issueListener");
    }

    /** Repair invalid IRIs, no listener. */
    public static LoadOptions defaults() {
        return new LoadOptions(IriHandling.REPAIR, issue -> { });
    }

    /** These options, but refusing invalid IRIs. */
    public LoadOptions strict() {
        return new LoadOptions(IriHandling.STRICT, issueListener);
    }

    /** These options, with a listener that is told about each issue as it is found. */
    public LoadOptions onIssue(Consumer<LoadIssue> listener) {
        return new LoadOptions(iriHandling, listener);
    }
}
