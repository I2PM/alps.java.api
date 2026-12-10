package net.i2pm.alps.sisi;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/**
 * The result of a SiSi run: the times and chances per subject and the findings of the model check.
 *
 * @param subjects the results per subject (interface subjects are not simulated)
 * @param findings what the model check found, in the order SiSi found it
 * @param valueStream the value stream (VSM) summary of the model
 * @param settings the settings of the run
 */
public record SimulationResult(List<SubjectResult> subjects, List<Finding> findings, ValueStreamSummary valueStream,
                               SiSiSettings settings) {

    public SimulationResult {
        subjects = List.copyOf(subjects);
        findings = List.copyOf(findings);
    }

    /** The result for a subject, by label or ID. */
    public Optional<SubjectResult> subject(String name) {
        return subjects.stream().filter(s -> s.name().equals(name)).findFirst();
    }

    /** The findings of one section of the model check, such as the construction problems. */
    public List<Finding> findings(Finding.Section section) {
        return findings.stream().filter(f -> f.section() == section).toList();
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
            sb.append("  VSM main/secondary/waiting: ").append(TimeStats.format(s.vsmMainProcessing().mean())).append(" / ")
                    .append(TimeStats.format(s.vsmSecondaryProcessing().mean())).append(" / ")
                    .append(TimeStats.format(s.vsmWaiting().mean())).append('\n');
            for (CategoryTime c : s.categoryTimes()) {
                sb.append("  category ").append(c.name()).append(": ").append(TimeStats.format(c.total().mean())).append('\n');
            }
            s.endStateChances().forEach((state, chance) ->
                    sb.append(String.format(java.util.Locale.ROOT, "  end state %s: %.2f%%%n", state, chance * 100)));
            sb.append(String.format(java.util.Locale.ROOT, "  sum of end state chances: %.2f%%%n", s.sumOfEndStateChances() * 100));
        }
        if (valueStream != null) {
            sb.append("#### Value stream: messages ").append(TimeStats.format(valueStream.messageTransmission().mean()))
                    .append(", main processing ").append(TimeStats.format(valueStream.mainProcessing().mean()))
                    .append(", secondary ").append(TimeStats.format(valueStream.secondaryProcessing().mean()))
                    .append(", waiting ").append(TimeStats.format(valueStream.waiting().mean())).append('\n');
        }
        sb.append("#### Model check: ").append(findings.size()).append(" finding(s)\n");
        sb.append(findings.stream().map(f -> "  " + f).collect(Collectors.joining("\n")));
        return sb.toString();
    }
}
