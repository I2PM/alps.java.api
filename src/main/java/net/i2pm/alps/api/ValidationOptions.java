package net.i2pm.alps.api;

import java.util.Arrays;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Which checks {@link PassDocument#validate()} runs, and whether validation also runs by itself when a document
 * is loaded or saved.
 * <p>
 * Validation never changes the model. By default it runs only when {@code validate()} is called. Examples:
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
 *
 * @param checks               the groups of checks to run; empty switches validation off
 * @param disabledRules        rules not to run (by {@link ValidationIssue#rule()})
 * @param minimumSeverity      findings below this severity are left out
 * @param onLoad               validate when the document is loaded
 * @param onSave               validate before the document is saved
 * @param failSaveOnErrors     refuse to save (with an {@link java.io.IOException}) if validation before saving
 *                             finds errors; implies {@code onSave}
 * @param listener             told about every report produced by {@code onLoad} or {@code onSave}
 */
public record ValidationOptions(Set<Check> checks, Set<String> disabledRules, ValidationIssue.Severity minimumSeverity,
                                boolean onLoad, boolean onSave, boolean failSaveOnErrors,
                                Consumer<ValidationReport> listener) {

    /** Groups of checks. */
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

    public ValidationOptions {
        checks = checks.isEmpty() ? Set.of() : Set.copyOf(EnumSet.copyOf(checks));
        disabledRules = Set.copyOf(disabledRules);
        Objects.requireNonNull(minimumSeverity, "minimumSeverity");
        Objects.requireNonNull(listener, "listener");
        onSave = onSave || failSaveOnErrors;
    }

    /** All checks, all severities, run only when {@link PassDocument#validate()} is called. */
    public static ValidationOptions defaults() {
        return new ValidationOptions(EnumSet.allOf(Check.class), Set.of(), ValidationIssue.Severity.INFO,
                false, false, false, report -> { });
    }

    /** No checks: {@code validate()} reports nothing, and nothing runs on load or save. */
    public static ValidationOptions off() {
        return new ValidationOptions(Set.of(), Set.of(), ValidationIssue.Severity.INFO, false, false, false,
                report -> { });
    }

    /** Whether any check is switched on. */
    public boolean enabled() {
        return !checks.isEmpty();
    }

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

    /** These options, not running the given rules. */
    public ValidationOptions disable(String... rules) {
        Set<String> disabled = new java.util.HashSet<>(disabledRules);
        disabled.addAll(Arrays.asList(rules));
        return new ValidationOptions(checks, disabled, minimumSeverity, onLoad, onSave, failSaveOnErrors, listener);
    }

    /** These options, leaving out findings below {@code severity}. */
    public ValidationOptions minimumSeverity(ValidationIssue.Severity severity) {
        return new ValidationOptions(checks, disabledRules, severity, onLoad, onSave, failSaveOnErrors, listener);
    }

    /** These options, also validating when a document is loaded. */
    public ValidationOptions validateOnLoad() {
        return new ValidationOptions(checks, disabledRules, minimumSeverity, true, onSave, failSaveOnErrors, listener);
    }

    /** These options, also validating before a document is saved. */
    public ValidationOptions validateOnSave() {
        return new ValidationOptions(checks, disabledRules, minimumSeverity, onLoad, true, failSaveOnErrors, listener);
    }

    /** These options, validating before saving and refusing to save a document with errors. */
    public ValidationOptions rejectSaveWithErrors() {
        return new ValidationOptions(checks, disabledRules, minimumSeverity, onLoad, true, true, listener);
    }

    /** These options, telling {@code listener} about every report produced on load or save. */
    public ValidationOptions onReport(Consumer<ValidationReport> reportListener) {
        return new ValidationOptions(checks, disabledRules, minimumSeverity, onLoad, onSave, failSaveOnErrors,
                reportListener);
    }

    /** Whether a rule of the given group runs with these options. */
    public boolean runs(Check group, String rule) {
        return checks.contains(group) && !disabledRules.contains(rule);
    }

    private ValidationOptions withChecks(Set<Check> newChecks) {
        return new ValidationOptions(newChecks, disabledRules, minimumSeverity, onLoad, onSave, failSaveOnErrors,
                listener);
    }
}
