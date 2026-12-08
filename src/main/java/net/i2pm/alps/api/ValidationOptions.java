package net.i2pm.alps.api;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Which checks {@link PassDocument#validate()} runs, and whether validation also runs by itself when a document
 * is loaded or saved.
 * <p>
 * Immutable; start from {@link #defaults()} or {@link #off()} and change what you need. Validation never changes
 * the model. By default it runs only when {@code validate()} is called. Examples:
 * <pre>{@code
 * // Validate every loaded document and log the findings
 * LoadOptions.defaults().validation(ValidationOptions.defaults().validateOnLoad().onReport(r -> log.info("{}", r)));
 *
 * // Refuse to save a document with errors; skip the interaction checks and one rule
 * doc.setValidationOptions(ValidationOptions.defaults().rejectSaveWithErrors()
 *         .without(Check.INTERACTION).disable("behavior-priority"));
 *
 * // Switch validation off entirely
 * doc.setValidationOptions(ValidationOptions.off());
 * }</pre>
 */
public final class ValidationOptions {

    /** Groups of checks. Later versions may add groups. */
    public enum Check {
        /**
         * What an element must have, and how many: a transition has one source and one target state, a send
         * transition a send condition naming the message, a behavior one initial state, a message exchange a
         * sender, receiver and message type, and so on. Checked with SHACL shapes derived from the
         * ontologies' restrictions, read strictly: what is missing is missing.
         */
        STRUCTURE,
        /** Types the ontologies declare disjoint on one element, such as a state that is a send and an end state. */
        CONTRADICTIONS,
        /**
         * Links to the wrong kind of element, judged by the ranges of the properties in the ontologies, such as a
         * transition whose target is a message specification.
         */
        LINK_TYPES,
        /**
         * Inside each behavior: states not reachable from the initial state, dead ends, transitions that do not
         * fit their source state, transitions or states outside any behavior.
         */
        BEHAVIOR,
        /**
         * Between subjects: every send has a matching receive in the partner's behavior and the other way
         * round, message exchanges are used, conditions agree with their message exchange, and the process
         * model has a start subject.
         */
        INTERACTION
    }

    private static final Consumer<ValidationReport> NO_LISTENER = report -> { };

    private final Set<Check> checks;
    private final Set<String> disabledRules;
    private final ValidationIssue.Severity minimumSeverity;
    private final boolean onLoad;
    private final boolean onSave;
    private final boolean rejectSaveWithErrors;
    private final Consumer<ValidationReport> reportListener;

    private ValidationOptions(Set<Check> checks, Set<String> disabledRules, ValidationIssue.Severity minimumSeverity,
                              boolean onLoad, boolean onSave, boolean rejectSaveWithErrors,
                              Consumer<ValidationReport> reportListener) {
        this.checks = checks.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(checks));
        this.disabledRules = Set.copyOf(disabledRules);
        this.minimumSeverity = Objects.requireNonNull(minimumSeverity, "minimumSeverity");
        this.onLoad = onLoad;
        this.onSave = onSave || rejectSaveWithErrors;
        this.rejectSaveWithErrors = rejectSaveWithErrors;
        this.reportListener = Objects.requireNonNull(reportListener, "reportListener");
    }

    /** All checks, all severities, run only when {@link PassDocument#validate()} is called. */
    public static ValidationOptions defaults() {
        return new ValidationOptions(EnumSet.allOf(Check.class), Set.of(), ValidationIssue.Severity.INFO,
                false, false, false, NO_LISTENER);
    }

    /** No checks: {@code validate()} reports nothing, and nothing runs on load or save. */
    public static ValidationOptions off() {
        return new ValidationOptions(Set.of(), Set.of(), ValidationIssue.Severity.INFO, false, false, false,
                NO_LISTENER);
    }

    // ---------------------------------------------------------------- changing

    /** These options, running only the given groups of checks. */
    public ValidationOptions only(Check... groups) {
        return withChecks(Set.of(groups));
    }

    /** These options, without the given groups of checks. */
    public ValidationOptions without(Check... groups) {
        Set<Check> remaining = checks.isEmpty() ? EnumSet.noneOf(Check.class) : EnumSet.copyOf(checks);
        Arrays.asList(groups).forEach(remaining::remove);
        return withChecks(remaining);
    }

    /** These options, not running the given rules (by {@link ValidationIssue#rule()}). */
    public ValidationOptions disable(String... rules) {
        Set<String> disabled = new HashSet<>(disabledRules);
        disabled.addAll(Arrays.asList(rules));
        return new ValidationOptions(checks, disabled, minimumSeverity, onLoad, onSave, rejectSaveWithErrors,
                reportListener);
    }

    /** These options, leaving out findings below {@code severity}. */
    public ValidationOptions minimumSeverity(ValidationIssue.Severity severity) {
        return new ValidationOptions(checks, disabledRules, severity, onLoad, onSave, rejectSaveWithErrors,
                reportListener);
    }

    /** These options, also validating when a document is loaded. */
    public ValidationOptions validateOnLoad() {
        return new ValidationOptions(checks, disabledRules, minimumSeverity, true, onSave, rejectSaveWithErrors,
                reportListener);
    }

    /** These options, also validating before a document is saved. */
    public ValidationOptions validateOnSave() {
        return new ValidationOptions(checks, disabledRules, minimumSeverity, onLoad, true, rejectSaveWithErrors,
                reportListener);
    }

    /**
     * These options, validating before saving and refusing to save (with an {@link java.io.IOException}) a
     * document with errors.
     */
    public ValidationOptions rejectSaveWithErrors() {
        return new ValidationOptions(checks, disabledRules, minimumSeverity, onLoad, true, true, reportListener);
    }

    /** These options, telling {@code listener} about every report produced on load or save. */
    public ValidationOptions onReport(Consumer<ValidationReport> listener) {
        return new ValidationOptions(checks, disabledRules, minimumSeverity, onLoad, onSave, rejectSaveWithErrors,
                listener);
    }

    private ValidationOptions withChecks(Set<Check> newChecks) {
        return new ValidationOptions(newChecks, disabledRules, minimumSeverity, onLoad, onSave, rejectSaveWithErrors,
                reportListener);
    }

    // ---------------------------------------------------------------- reading

    /** The groups of checks that run; empty means validation is off. */
    public Set<Check> checks() {
        return checks;
    }

    /** The rules that do not run. */
    public Set<String> disabledRules() {
        return disabledRules;
    }

    /** Findings below this severity are left out. */
    public ValidationIssue.Severity minimumSeverity() {
        return minimumSeverity;
    }

    /** Whether any check is switched on. */
    public boolean isEnabled() {
        return !checks.isEmpty();
    }

    /** Whether the document is validated when it is loaded. */
    public boolean validatesOnLoad() {
        return onLoad;
    }

    /** Whether the document is validated before it is saved. */
    public boolean validatesOnSave() {
        return onSave;
    }

    /** Whether saving a document with errors is refused. */
    public boolean rejectsSaveWithErrors() {
        return rejectSaveWithErrors;
    }

    /** Told about every report produced on load or save. */
    public Consumer<ValidationReport> reportListener() {
        return reportListener;
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof ValidationOptions other && checks.equals(other.checks)
                && disabledRules.equals(other.disabledRules) && minimumSeverity == other.minimumSeverity
                && onLoad == other.onLoad && onSave == other.onSave
                && rejectSaveWithErrors == other.rejectSaveWithErrors && reportListener.equals(other.reportListener);
    }

    @Override
    public int hashCode() {
        return Objects.hash(checks, disabledRules, minimumSeverity, onLoad, onSave, rejectSaveWithErrors,
                reportListener);
    }

    @Override
    public String toString() {
        return "ValidationOptions[checks=" + checks + ", disabledRules=" + disabledRules + ", minimumSeverity="
                + minimumSeverity + ", onLoad=" + onLoad + ", onSave=" + onSave + ", rejectSaveWithErrors="
                + rejectSaveWithErrors + "]";
    }
}
