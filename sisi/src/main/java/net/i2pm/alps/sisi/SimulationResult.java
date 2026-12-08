package net.i2pm.alps.sisi;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The result of a SiSi run: the times and chances per subject and the findings of the model check.
 *
 * @param subjects the results per subject (interface subjects are not simulated)
 * @param findings what the model check found, in the order SiSi found it
 * @param settings the settings of the run
 */
public record SimulationResult(List<SubjectResult> subjects, List<Finding> findings, SiSiSettings settings) {

    public SimulationResult {
        subjects = List.copyOf(subjects);
        findings = List.copyOf(findings);
    }

    /** The result for a subject, by label or ID. */
    public Optional<SubjectResult> subject(String name) {
        return subjects.stream().filter(s -> s.name().equals(name)).findFirst();
    }

    /** The findings of one severity. */
    public List<Finding> findings(Finding.Severity severity) {
        return findings.stream().filter(f -> f.severity() == severity).toList();
    }

    /** A plain-text report like SiSi's: results per subject, then the model check. */
    public String report() {
        StringBuilder sb = new StringBuilder();
        for (SubjectResult s : subjects) {
            sb.append("#### ").append(s.name()).append('\n');
            if (!s.simulated()) {
                sb.append("  not simulated\n");
                continue;
            }
            sb.append("  active duration:  ").append(s.activeDuration()).append('\n');
            sb.append("  waiting:          ").append(s.waitingDuration()).append('\n');
            sb.append("  until activation: ").append(s.waitingUntilActivation()).append('\n');
            sb.append("  billed:           ").append(s.billedDuration()).append('\n');
            sb.append(String.format(java.util.Locale.ROOT, "  costs:            mean %.2f, min %.2f, max %.2f%n", s.costs().mean(),
                    s.costs().min(), s.costs().max()));
            s.endStateChances().forEach((state, chance) ->
                    sb.append(String.format(java.util.Locale.ROOT, "  end state %s: %.2f%%%n", state, chance * 100)));
            sb.append(String.format(java.util.Locale.ROOT, "  sum of end state chances: %.2f%%%n", s.sumOfEndStateChances() * 100));
        }
        sb.append("#### Model check: ").append(findings.size()).append(" finding(s)\n");
        sb.append(findings.stream().map(f -> "  " + f).collect(Collectors.joining("\n")));
        return sb.toString();
    }
}
