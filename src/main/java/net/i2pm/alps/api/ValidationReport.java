package net.i2pm.alps.api;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.stream.Collectors;

/**
 * The result of {@link PassDocument#validate()}: all findings, ordered by severity (errors first), rule and
 * element.
 *
 * @param issues the findings
 */
public record ValidationReport(List<ValidationIssue> issues) {

    public ValidationReport {
        issues = List.copyOf(issues);
    }

    /** Whether no rule reported an error. Warnings and information do not count. */
    public boolean conforms() {
        return errors().isEmpty();
    }

    /** The findings with severity {@link ValidationIssue.Severity#ERROR}. */
    public List<ValidationIssue> errors() {
        return withSeverity(ValidationIssue.Severity.ERROR);
    }

    /** The findings with severity {@link ValidationIssue.Severity#WARNING}. */
    public List<ValidationIssue> warnings() {
        return withSeverity(ValidationIssue.Severity.WARNING);
    }

    /** The findings about one element. */
    public List<ValidationIssue> about(PassElement element) {
        return issues.stream().filter(i -> i.elementIri().equals(element.iri())).toList();
    }

    /** The findings of one rule. */
    public List<ValidationIssue> ofRule(String rule) {
        return issues.stream().filter(i -> i.rule().equals(rule)).toList();
    }

    /** How many findings each rule reported, sorted by rule. */
    public Map<String, Long> countByRule() {
        return issues.stream().collect(Collectors.groupingBy(ValidationIssue::rule, TreeMap::new,
                Collectors.counting()));
    }

    private List<ValidationIssue> withSeverity(ValidationIssue.Severity severity) {
        return issues.stream().filter(i -> i.severity() == severity).toList();
    }

    @Override
    public String toString() {
        if (issues.isEmpty()) return "No findings";
        return issues.size() + " finding(s): " + errors().size() + " error(s), " + warnings().size()
                + " warning(s)\n" + issues.stream().map(i -> "  " + i).collect(Collectors.joining("\n"));
    }
}
