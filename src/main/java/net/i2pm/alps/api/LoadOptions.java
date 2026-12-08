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
 * @param validation    the loaded document's validation options (see {@link PassDocument#validationOptions()});
 *                      with {@link ValidationOptions#validateOnLoad()} the document is validated right after loading
 */
public record LoadOptions(IriHandling iriHandling, Consumer<LoadIssue> issueListener, ValidationOptions validation) {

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
        Objects.requireNonNull(validation, "validation");
    }

    /** Repair invalid IRIs, no listener, {@link ValidationOptions#defaults()} (validation only when asked for). */
    public static LoadOptions defaults() {
        return new LoadOptions(IriHandling.REPAIR, issue -> { }, ValidationOptions.defaults());
    }

    /** These options, but refusing invalid IRIs. */
    public LoadOptions strict() {
        return new LoadOptions(IriHandling.STRICT, issueListener, validation);
    }

    /** These options, with a listener that is told about each issue as it is found. */
    public LoadOptions onIssue(Consumer<LoadIssue> listener) {
        return new LoadOptions(iriHandling, listener, validation);
    }

    /** These options, giving the loaded document these validation options. */
    public LoadOptions validation(ValidationOptions options) {
        return new LoadOptions(iriHandling, issueListener, options);
    }
}
