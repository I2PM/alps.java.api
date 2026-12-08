package net.i2pm.alps.api;

import java.util.Objects;
import java.util.Optional;

/**
 * One finding of {@link PassDocument#validate()}.
 *
 * @param severity   how serious the finding is
 * @param rule       the rule that found it, such as {@code transition-source}; stable, so it can be used to
 *                   disable a rule (see {@link ValidationOptions#disable})
 * @param check      the group of checks the rule belongs to
 * @param elementIri the element the finding is about
 * @param message    a readable description
 */
public record ValidationIssue(Severity severity, String rule, ValidationOptions.Check check, String elementIri,
                              String message) {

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

    public ValidationIssue {
        Objects.requireNonNull(severity, "severity");
        Objects.requireNonNull(rule, "rule");
        Objects.requireNonNull(check, "check");
        Objects.requireNonNull(elementIri, "elementIri");
        Objects.requireNonNull(message, "message");
    }

    /** The element the finding is about, as a view of {@code document}. */
    public Optional<PassElement> element(PassDocument document) {
        return document.element(elementIri);
    }

    @Override
    public String toString() {
        return severity + " [" + rule + "] " + message + " (" + elementIri + ")";
    }
}
