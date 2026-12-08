package net.i2pm.alps.api;

import java.util.Objects;
import java.util.Optional;

/**
 * One finding of {@link PassDocument#validate()}. Issues are created by the library; later versions may add
 * information to them.
 */
public final class ValidationIssue {

    /** How serious a finding is. */
    public enum Severity {
        /** Informational: the model is unusual, but may well be intended. */
        INFO,
        /** Probably a modelling mistake, or the model is incomplete. */
        WARNING,
        /** The model breaks a rule of PASS or ALPS. */
        ERROR;

        /** Whether this severity is at least as serious as {@code other}. */
        public boolean atLeast(Severity other) {
            return compareTo(other) >= 0;
        }
    }

    private final Severity severity;
    private final String rule;
    private final ValidationOptions.Check check;
    private final String elementIri;
    private final String message;

    /** Used by the library; applications get issues from validation and should not rely on this constructor. */
    public ValidationIssue(Severity severity, String rule, ValidationOptions.Check check, String elementIri,
                           String message) {
        this.severity = Objects.requireNonNull(severity, "severity");
        this.rule = Objects.requireNonNull(rule, "rule");
        this.check = Objects.requireNonNull(check, "check");
        this.elementIri = Objects.requireNonNull(elementIri, "elementIri");
        this.message = Objects.requireNonNull(message, "message");
    }

    /** How serious the finding is. */
    public Severity severity() {
        return severity;
    }

    /**
     * The rule that found it, such as {@code transition-source}; stable, so it can be used to disable a rule (see
     * {@link ValidationOptions#disable}).
     */
    public String rule() {
        return rule;
    }

    /** The group of checks the rule belongs to. */
    public ValidationOptions.Check check() {
        return check;
    }

    /** The IRI of the element the finding is about. */
    public String elementIri() {
        return elementIri;
    }

    /** A readable description. */
    public String message() {
        return message;
    }

    /** The element the finding is about, as a view of {@code document}. */
    public Optional<PassElement> element(PassDocument document) {
        return document.element(elementIri);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ValidationIssue other && severity == other.severity && rule.equals(other.rule)
                && check == other.check && elementIri.equals(other.elementIri) && message.equals(other.message);
    }

    @Override
    public int hashCode() {
        return Objects.hash(severity, rule, check, elementIri, message);
    }

    @Override
    public String toString() {
        return severity + " [" + rule + "] " + message + " (" + elementIri + ")";
    }
}
