package net.i2pm.alps.verification;

import java.util.Comparator;
import java.util.List;

/**
 * The result of a verification.
 *
 * @param specification  the specification
 * @param implementation the implementing model
 * @param mode           how unknown things were treated
 * @param findings       all findings, most serious first
 */
public record VerificationReport(Finding.Element specification, Finding.Element implementation, Mode mode,
                                 List<Finding> findings) {

    /** The overall result. */
    public enum Result {
        VALID("valid"), NOT_VALID("not valid"), NOT_FULLY_CHECKED("not fully checked");

        private final String text;

        Result(String text) {
            this.text = text;
        }

        public String text() {
            return text;
        }
    }

    public VerificationReport {
        findings = findings.stream().sorted(Comparator.comparing(Finding::severity)).toList();
    }

    /** Never {@code VALID} if something was skipped or the specification contradicts itself. */
    public Result result() {
        if (has(Severity.ERROR)) return Result.NOT_VALID;
        return has(Severity.SPECIFICATION_ERROR) || has(Severity.NOT_CHECKED) ? Result.NOT_FULLY_CHECKED : Result.VALID;
    }

    public List<Finding> findings(Severity severity) {
        return findings.stream().filter(f -> f.severity() == severity).toList();
    }

    private boolean has(Severity severity) {
        return !findings(severity).isEmpty();
    }

    /** The report as text. */
    @Override
    public String toString() {
        StringBuilder sb = new StringBuilder().append('"').append(implementation.name()).append("\" implements \"")
                .append(specification.name()).append("\": ").append(result().text())
                .append(mode == Mode.STRICT ? " (strict)\n" : " (open world)\n");
        findings.forEach(f -> sb.append("  ").append(f).append('\n'));
        return sb.toString();
    }

    /** The report as JSON. */
    public String toJson() {
        StringBuilder sb = new StringBuilder("{\n  \"specification\": ").append(json(specification))
                .append(",\n  \"implementation\": ").append(json(implementation))
                .append(",\n  \"mode\": ").append(json(mode == Mode.STRICT ? "strict" : "open world"))
                .append(",\n  \"result\": ").append(json(result().text())).append(",\n  \"findings\": [");
        for (int i = 0; i < findings.size(); i++) {
            Finding f = findings.get(i);
            sb.append(i == 0 ? "\n" : ",\n").append("    {\"rule\": ").append(json(f.rule()))
                    .append(", \"severity\": ").append(json(f.severity().text()))
                    .append(", \"inSpecification\": ").append(f.inSpecification().map(VerificationReport::json).orElse("null"))
                    .append(", \"inImplementation\": ").append(f.inImplementation().map(VerificationReport::json).orElse("null"))
                    .append(", \"message\": ").append(json(f.message()))
                    .append(", \"path\": [").append(String.join(", ", f.path().stream().map(VerificationReport::json).toList()))
                    .append("]}");
        }
        return sb.append(findings.isEmpty() ? "]\n}\n" : "\n  ]\n}\n").toString();
    }

    private static String json(Finding.Element e) {
        return "{\"name\": " + json(e.name()) + ", \"iri\": " + json(e.iri()) + "}";
    }

    private static String json(String s) {
        StringBuilder sb = new StringBuilder("\"");
        for (char c : s.toCharArray()) {
            if (c == '"' || c == '\\') sb.append('\\').append(c);
            else if (c < 0x20) sb.append(String.format("\\u%04x", (int) c));
            else sb.append(c);
        }
        return sb.append('"').toString();
    }
}
