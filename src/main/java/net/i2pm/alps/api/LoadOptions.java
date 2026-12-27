package net.i2pm.alps.api;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * How a document is loaded. Immutable; start from {@link #defaults()} and change what you need.
 * <p>
 * Example: {@code PassDocument.load(file, LoadOptions.defaults().onIssue(issue -> log.warn(issue.message())))}
 */
public final class LoadOptions {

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

    private static final Consumer<LoadIssue> NO_LISTENER = issue -> { };

    private final IriHandling iriHandling;
    private final Consumer<LoadIssue> issueListener;
    private final ValidationOptions validation;
    private final boolean remoteContexts;

    private LoadOptions(IriHandling iriHandling, Consumer<LoadIssue> issueListener, ValidationOptions validation,
                        boolean remoteContexts) {
        this.iriHandling = Objects.requireNonNull(iriHandling, "iriHandling");
        this.issueListener = Objects.requireNonNull(issueListener, "issueListener");
        this.validation = Objects.requireNonNull(validation, "validation");
        this.remoteContexts = remoteContexts;
    }

    /** Repair invalid IRIs, no listener, {@link ValidationOptions#defaults()} (validation only when asked for). */
    public static LoadOptions defaults() {
        return new LoadOptions(IriHandling.REPAIR, NO_LISTENER, ValidationOptions.defaults(), false);
    }

    /** These options, but refusing invalid IRIs. */
    public LoadOptions strict() {
        return new LoadOptions(IriHandling.STRICT, issueListener, validation, remoteContexts);
    }

    /** These options, repairing invalid IRIs. */
    public LoadOptions repairIris() {
        return new LoadOptions(IriHandling.REPAIR, issueListener, validation, remoteContexts);
    }

    /** These options, with a listener that is told about each issue as it is found. */
    public LoadOptions onIssue(Consumer<LoadIssue> listener) {
        return new LoadOptions(iriHandling, listener, validation, remoteContexts);
    }

    /**
     * These options, giving the loaded document these validation options; with
     * {@link ValidationOptions#validateOnLoad()} the document is validated right after loading.
     */
    public LoadOptions validation(ValidationOptions options) {
        return new LoadOptions(iriHandling, issueListener, options, remoteContexts);
    }

    /**
     * These options, also loading contexts that a JSON-LD document only refers to ({@code "@context": "https://..."}).
     * Without this, such a document is refused, because loading it would make this computer contact any address the
     * document names. Only for documents from people you trust.
     */
    public LoadOptions allowRemoteContexts() {
        return new LoadOptions(iriHandling, issueListener, validation, true);
    }

    /** What to do with IRIs that are not valid. */
    public IriHandling iriHandling() {
        return iriHandling;
    }

    /**
     * Called for every {@link LoadIssue} while loading; the issues are also available afterwards through
     * {@link PassDocument#loadIssues()}.
     */
    public Consumer<LoadIssue> issueListener() {
        return issueListener;
    }

    /** The loaded document's validation options (see {@link PassDocument#validationOptions()}). */
    public ValidationOptions validation() {
        return validation;
    }

    /** Whether contexts a JSON-LD document only refers to are loaded (see {@link #allowRemoteContexts()}). */
    public boolean loadsRemoteContexts() {
        return remoteContexts;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof LoadOptions other && iriHandling == other.iriHandling
                && issueListener.equals(other.issueListener) && validation.equals(other.validation)
                && remoteContexts == other.remoteContexts;
    }

    @Override
    public int hashCode() {
        return Objects.hash(iriHandling, issueListener, validation, remoteContexts);
    }

    @Override
    public String toString() {
        return "LoadOptions[iriHandling=" + iriHandling + ", validation=" + validation
                + ", remoteContexts=" + remoteContexts + "]";
    }
}
