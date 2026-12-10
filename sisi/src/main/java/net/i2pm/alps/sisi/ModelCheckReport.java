package net.i2pm.alps.sisi;

import net.i2pm.alps.api.ValidationIssue;
import net.i2pm.alps.api.ValidationReport;

import java.util.List;
import java.util.Optional;

/**
 * What {@link ModelCheck} found: SiSi's findings in the Visio add-in's sections, the ontology validation if it ran,
 * and advice what to do next. {@link #toString()} is a text report for people, {@link #toJson()} the same for programs
 * and agents (its format is fixed: see FORMAT.md of alps.conformance).
 */
public final class ModelCheckReport {

    private final String modelIri;
    private final int depth;
    private final ValidationReport validation;
    private final boolean validationReused;
    private final boolean simulated;
    private final List<Finding> findings;

    ModelCheckReport(String modelIri, int depth, ValidationReport validation, boolean validationReused,
                     boolean simulated, List<Finding> findings) {
        this.modelIri = modelIri;
        this.depth = depth;
        this.validation = validation;
        this.validationReused = validationReused;
        this.simulated = simulated;
        this.findings = findings == null ? List.of() : List.copyOf(findings);
    }

    /** The IRI of the checked process model. */
    public String modelIri() {
        return modelIri;
    }

    /** The recursion depth of the SiSi run. */
    public int depth() {
        return depth;
    }

    /** The ontology validation, if the check included it. */
    public Optional<ValidationReport> validation() {
        return Optional.ofNullable(validation);
    }

    /** Whether the validation was taken from an earlier validation of the unchanged document. */
    public boolean validationReused() {
        return validationReused;
    }

    /** Whether SiSi ran; it does not if the validation found errors (unless the options say otherwise). */
    public boolean simulated() {
        return simulated;
    }

    /** All of SiSi's findings, section by section in the order SiSi found them. */
    public List<Finding> findings() {
        return findings;
    }

    /** The findings of one section. */
    public List<Finding> findings(Finding.Section section) {
        return findings.stream().filter(f -> f.section() == section).toList();
    }

    /** The findings to fix first: the structure of the model is broken. */
    public List<Finding> constructionProblems() {
        return findings(Finding.Section.CONSTRUCTION);
    }

    public List<Finding> additionalProblems() {
        return findings(Finding.Section.ADDITIONAL);
    }

    public List<Finding> runtimeChanceProblems() {
        return findings(Finding.Section.RUNTIME_CHANCE);
    }

    /** Whether nothing was found: no validation errors and no SiSi findings. Validation warnings do not count. */
    public boolean isClean() {
        return (validation == null || validation.conforms()) && simulated && findings.isEmpty();
    }

    /** What to do next, as the Visio add-in tells its agents. */
    public String advice() {
        if (validation != null && !validation.conforms() && !simulated) {
            return "The ontology validation found " + validation.errors().size() + " error(s), so SiSi did not run: its"
                    + " results would not be meaningful. Fix the validation errors first, then check again.";
        }
        String prefix = validation != null && !validation.conforms()
                ? "The ontology validation found " + validation.errors().size() + " error(s): fix them first. " : "";
        if (!constructionProblems().isEmpty()) {
            return prefix + "Fix the construction problems first (structure: messages of the SID that a behavior never"
                    + " sends or receives, missing start states, transitions without partner or message), then check"
                    + " again. The other findings are often consequences of them: ignore them until there are no"
                    + " construction problems.";
        }
        if (!findings.isEmpty()) {
            return prefix + "No construction problems. The other findings are hints of the simulation (responses that"
                    + " never come, chances of paths and end states)"
                    + (depth < 3 ? "; for more reliable runtime chances check again with depth " + (depth < 2 ? "2 or 3" : "3")
                    + " (slower)" : "") + ". Fix those that point to a real modelling error (e.g. subjects waiting for each"
                    + " other). A sum of chances to reach an end state of 0 is normal for a behavior that runs in a cycle.";
        }
        if (depth < 2) {
            return prefix + "The simulation found no problems at depth 1. For the runtime chances check again with depth"
                    + " 2 or 3 (slower).";
        }
        return prefix + "The simulation found no problems.";
    }

    /** A text report: the validation if it ran, then SiSi's findings section by section, then the advice. */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder("Model check of ").append(modelIri).append(" (depth ").append(depth).append(")\n");
        if (validation != null) {
            sb.append("#### Ontology validation").append(validationReused ? " (reused)" : "").append(": ")
                    .append(validation.errors().size()).append(" error(s), ").append(validation.warnings().size())
                    .append(" warning(s)\n");
            for (ValidationIssue i : validation.issues()) sb.append("  ").append(i).append('\n');
        }
        if (!simulated) {
            sb.append("#### SiSi did not run\n");
        } else {
            section(sb, "Construction Problems", Finding.Section.CONSTRUCTION);
            section(sb, "Additional Problems", Finding.Section.ADDITIONAL);
            section(sb, "Runtime Chance Problems", Finding.Section.RUNTIME_CHANCE);
        }
        return sb.append("Advice: ").append(advice()).append('\n').toString();
    }

    private void section(StringBuilder sb, String title, Finding.Section section) {
        List<Finding> list = findings(section);
        sb.append("#### ").append(title).append(" (").append(list.size()).append(")\n");
        for (Finding f : list) sb.append("  ").append(f).append('\n');
    }

    /** The report as JSON, in the format all PASS libraries write (FORMAT.md of alps.conformance). */
    public String toJson() {
        StringBuilder sb = new StringBuilder("{\n");
        sb.append("  \"model\": ").append(Json.string(modelIri)).append(",\n");
        sb.append("  \"depth\": ").append(depth).append(",\n");
        if (validation == null) {
            sb.append("  \"validation\": null,\n");
        } else {
            sb.append("  \"validation\": {\"reused\": ").append(validationReused).append(", \"errors\": ")
                    .append(validation.errors().size()).append(", \"warnings\": ").append(validation.warnings().size())
                    .append(", \"issues\": [");
            List<ValidationIssue> issues = validation.issues();
            for (int i = 0; i < issues.size(); i++) {
                ValidationIssue v = issues.get(i);
                sb.append("\n    {\"severity\": ").append(Json.string(v.severity().name()))
                        .append(", \"rule\": ").append(Json.string(v.rule()))
                        .append(", \"check\": ").append(Json.string(v.check().name()))
                        .append(", \"element\": ").append(Json.string(v.elementIri()))
                        .append(", \"message\": ").append(Json.string(v.message())).append('}')
                        .append(i < issues.size() - 1 ? "," : "\n  ");
            }
            sb.append("]},\n");
        }
        sb.append("  \"simulated\": ").append(simulated).append(",\n");
        sb.append("  \"counts\": {\"construction\": ").append(constructionProblems().size())
                .append(", \"additional\": ").append(additionalProblems().size())
                .append(", \"runtimeChance\": ").append(runtimeChanceProblems().size()).append("},\n");
        sb.append("  \"advice\": ").append(Json.string(advice())).append(",\n");
        sb.append("  \"findings\": [");
        for (int i = 0; i < findings.size(); i++) {
            Finding f = findings.get(i);
            sb.append("\n    {\"section\": ").append(Json.string(f.section().name()))
                    .append(", \"severity\": ").append(Json.string(f.severity().name()))
                    .append(", \"subject\": ").append(Json.string(f.subject()))
                    .append(", \"element\": ").append(Json.string(f.elementIri()))
                    .append(", \"message\": ").append(Json.string(f.message())).append('}')
                    .append(i < findings.size() - 1 ? "," : "\n  ");
        }
        return sb.append("]\n}\n").toString();
    }
}
