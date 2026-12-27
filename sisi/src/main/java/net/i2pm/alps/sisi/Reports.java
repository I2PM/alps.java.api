package net.i2pm.alps.sisi;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Reports of a SiSi run, in place of the add-in's Excel export: CSV tables for spreadsheets and further processing,
 * and a self-contained HTML page to read. Times are in hours.
 */
public final class Reports {

    private Reports() { }

    // ---------------------------------------------------------------- CSV

    /** One row per subject: all times (hours), costs, chances and whether the times are known. */
    public static String subjectsCsv(SimulationResult result) {
        List<String> header = new ArrayList<>(List.of("subject", "simulated", "activeKnown", "responsesKnown",
                "firstSendsKnown"));
        for (String t : List.of("active", "waiting", "untilActivation", "billed", "vsmMain", "vsmSecondary", "vsmWaiting")) {
            header.addAll(List.of(t + "MeanH", t + "SdH", t + "MinH", t + "MaxH"));
        }
        header.addAll(List.of("costMean", "costMin", "costMax", "sumOfEndStateChances", "category"));
        StringBuilder sb = new StringBuilder(String.join(";", header)).append('\n');
        for (SubjectResult s : result.subjects()) {
            List<String> row = new ArrayList<>(List.of(csv(s.name()), String.valueOf(s.simulated()),
                    String.valueOf(s.activeDuration().known()), String.valueOf(s.responsePathsKnown()),
                    String.valueOf(s.firstSendPathsKnown())));
            for (TimeStats t : List.of(s.activeDuration(), s.waitingDuration(), s.waitingUntilActivation(),
                    s.billedDuration(), s.vsmMainProcessing(), s.vsmSecondaryProcessing(), s.vsmWaiting())) {
                row.addAll(List.of(hours(t.mean()), hours(t.standardDeviation()), hours(t.min()), hours(t.max())));
            }
            row.addAll(List.of(number(s.costs().mean()), number(s.costs().min()), number(s.costs().max()),
                    number(s.sumOfEndStateChances()), csv(s.category())));
            sb.append(String.join(";", row)).append('\n');
        }
        return sb.toString();
    }

    /** One row per end state of each subject with its chance. */
    public static String endStatesCsv(SimulationResult result) {
        StringBuilder sb = new StringBuilder("subject;endState;chance\n");
        for (SubjectResult s : result.subjects()) {
            s.endStateChances().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e ->
                    sb.append(csv(s.name())).append(';').append(csv(e.getKey())).append(';')
                            .append(number(e.getValue())).append('\n'));
        }
        return sb.toString();
    }

    /** One row per finding of the model check. */
    public static String findingsCsv(SimulationResult result) {
        StringBuilder sb = new StringBuilder("section;severity;subject;element;message\n");
        for (Finding f : result.findings()) {
            sb.append(f.section()).append(';').append(f.severity()).append(';').append(csv(f.subject())).append(';').append(csv(f.elementIri()))
                    .append(';').append(csv(f.message())).append('\n');
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- HTML

    /** A self-contained HTML page: overview, subjects, value stream summary, categories and the model check. */
    public static String html(SimulationResult result, String title) {
        StringBuilder sb = new StringBuilder();
        sb.append("<!DOCTYPE html>\n<html lang=\"en\"><head><meta charset=\"utf-8\"><title>").append(esc(title))
                .append("</title>\n<style>")
                .append("body{font-family:system-ui,sans-serif;margin:2rem;color:#222;max-width:1200px}")
                .append("table{border-collapse:collapse;margin:.5rem 0 1.5rem}")
                .append("th,td{border:1px solid #ccc;padding:.25rem .5rem;text-align:right}")
                .append("th{background:#f2f2f2}td.l,th.l{text-align:left}")
                .append(".unknown{color:#a60}.ERROR{color:#b00}.WARNING{color:#a60}.NOTE{color:#555}")
                .append("</style></head><body>\n");
        sb.append("<h1>").append(esc(title)).append("</h1>\n");
        SiSiSettings st = result.settings();
        sb.append("<p>SiSi (SimpleSim) for Java. Recursion depth ").append(st.maxRecursionDepth())
                .append(", min/max at ").append(st.sigmasForMinMax()).append(" sigmas, ")
                .append(st.useAbsoluteMinMax() ? "absolute" : "weighted").append(" min/max. Times in hours; ")
                .append("<span class=\"unknown\">orange</span> times are not fully known.</p>\n");

        sb.append("<h2>Subjects</h2>\n<table><tr><th class=\"l\">Subject</th><th>Active (mean)</th><th>sd</th>")
                .append("<th>min</th><th>max</th><th>Waiting</th><th>Until activation</th><th>Billed</th>")
                .append("<th>Costs</th><th>End state chances</th></tr>\n");
        for (SubjectResult s : result.subjects()) {
            sb.append("<tr><td class=\"l\">").append(esc(s.name())).append("</td>");
            if (!s.simulated()) {
                sb.append("<td colspan=\"9\" class=\"l\">not simulated (see the model check)</td></tr>\n");
                continue;
            }
            String cls = s.activeDuration().known() ? "" : " class=\"unknown\"";
            sb.append("<td").append(cls).append(">").append(hours(s.activeDuration().mean())).append("</td><td")
                    .append(cls).append(">").append(hours(s.activeDuration().standardDeviation())).append("</td><td")
                    .append(cls).append(">").append(hours(s.activeDuration().min())).append("</td><td").append(cls)
                    .append(">").append(hours(s.activeDuration().max())).append("</td>");
            sb.append(cell(s.waitingDuration())).append(cell(s.waitingUntilActivation())).append(cell(s.billedDuration()));
            sb.append("<td>").append(number(s.costs().mean())).append("</td><td>")
                    .append(percent(s.sumOfEndStateChances())).append("</td></tr>\n");
        }
        sb.append("</table>\n");

        for (SubjectResult s : result.subjects()) {
            if (!s.simulated()) continue;
            sb.append("<h3>").append(esc(s.name())).append("</h3>\n<table><tr><th class=\"l\">Time</th><th>mean</th>")
                    .append("<th>sd</th><th>min</th><th>max</th></tr>\n");
            row(sb, "Overall active time", s.activeDuration());
            row(sb, "Inactive/waiting time", s.waitingDuration());
            row(sb, "Time until first activation", s.waitingUntilActivation());
            row(sb, "Billed time", s.billedDuration());
            row(sb, "VSM main processing time", s.vsmMainProcessing());
            row(sb, "VSM secondary processing time", s.vsmSecondaryProcessing());
            row(sb, "VSM internal waiting time", s.vsmWaiting());
            sb.append("</table>\n<table><tr><th class=\"l\">End state</th><th>Chance</th></tr>\n");
            s.endStateChances().entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e ->
                    sb.append("<tr><td class=\"l\">").append(esc(e.getKey())).append("</td><td>")
                            .append(percent(e.getValue())).append("</td></tr>\n"));
            sb.append("</table>\n");
            if (!s.categoryTimes().isEmpty()) categories(sb, s.categoryTimes());
        }

        ValueStreamSummary v = result.valueStream();
        sb.append("<h2>Value stream summary</h2>\n<table><tr><th class=\"l\">Time</th><th>mean</th><th>min</th><th>max</th></tr>\n");
        sb.append(summaryRow("Message transmission (all messages)", v.messageTransmission()));
        sb.append(summaryRow("Main processing (all subjects)", v.mainProcessing()));
        sb.append(summaryRow("Secondary processing (all subjects)", v.secondaryProcessing()));
        sb.append(summaryRow("Waiting (all subjects)", v.waiting()));
        sb.append("<tr><td class=\"l\">Conveyance (internal)</td><td>").append(hours(v.conveyanceInternal()))
                .append("</td><td></td><td></td></tr>\n<tr><td class=\"l\">Conveyance (external)</td><td>")
                .append(hours(v.conveyanceExternal())).append("</td><td></td><td></td></tr>\n")
                .append("<tr><td class=\"l\">Information flow (internal)</td><td>").append(hours(v.informationFlowInternal()))
                .append("</td><td></td><td></td></tr>\n<tr><td class=\"l\">Information flow (external)</td><td>")
                .append(hours(v.informationFlowExternal())).append("</td><td></td><td></td></tr>\n</table>\n");
        if (!v.processCategories().isEmpty()) {
            sb.append("<h3>Element categories of the process</h3>\n");
            categories(sb, v.processCategories());
        }
        if (!v.messageCategories().isEmpty()) {
            sb.append("<h3>Message categories</h3>\n<table><tr><th class=\"l\">Category</th><th>Messages</th>")
                    .append("<th>Transmission (mean)</th></tr>\n");
            for (ValueStreamSummary.MessageCategoryTime m : v.messageCategories()) {
                sb.append("<tr><td class=\"l\">").append(esc(m.name())).append("</td><td>").append(m.messages())
                        .append("</td><td>").append(hours(m.time().mean())).append("</td></tr>\n");
            }
            sb.append("</table>\n");
        }

        sb.append("<h2>Model check (").append(result.findings().size()).append(")</h2>\n<table><tr>")
                .append("<th class=\"l\">Severity</th><th class=\"l\">Subject</th><th class=\"l\">Finding</th></tr>\n");
        for (Finding f : result.findings()) {
            sb.append("<tr class=\"").append(f.severity()).append("\"><td class=\"l\">").append(f.severity())
                    .append("</td><td class=\"l\">").append(esc(f.subject())).append("</td><td class=\"l\">")
                    .append(esc(f.message())).append("</td></tr>\n");
        }
        sb.append("</table>\n</body></html>\n");
        return sb.toString();
    }

    private static void categories(StringBuilder sb, List<CategoryTime> categories) {
        sb.append("<table><tr><th class=\"l\">Category</th><th>Total (mean)</th><th>Do states</th>")
                .append("<th>Send states</th><th>Receive states</th></tr>\n");
        for (CategoryTime c : categories) {
            sb.append("<tr><td class=\"l\">").append(esc(c.name())).append("</td><td>").append(hours(c.total().mean()))
                    .append("</td><td>").append(hours(c.doStates().mean())).append("</td><td>")
                    .append(hours(c.sendStates().mean())).append("</td><td>").append(hours(c.receiveStates().mean()))
                    .append("</td></tr>\n");
        }
        sb.append("</table>\n");
    }

    private static void row(StringBuilder sb, String label, TimeStats t) {
        String cls = t.known() ? "" : " class=\"unknown\"";
        sb.append("<tr><td class=\"l\">").append(esc(label)).append("</td><td").append(cls).append(">")
                .append(hours(t.mean())).append("</td><td").append(cls).append(">").append(hours(t.standardDeviation()))
                .append("</td><td").append(cls).append(">").append(hours(t.min())).append("</td><td").append(cls)
                .append(">").append(hours(t.max())).append("</td></tr>\n");
    }

    private static String summaryRow(String label, TimeStats t) {
        return "<tr><td class=\"l\">" + esc(label) + "</td><td>" + hours(t.mean()) + "</td><td>" + hours(t.min())
                + "</td><td>" + hours(t.max()) + "</td></tr>\n";
    }

    private static String cell(TimeStats t) {
        return "<td" + (t.known() ? "" : " class=\"unknown\"") + ">" + hours(t.mean()) + "</td>";
    }

    static String hours(Duration d) {
        return String.format(Locale.ROOT, "%.2f", d.toNanos() / 3_600_000_000_000d);
    }

    private static String number(double v) {
        return String.format(Locale.ROOT, "%.4f", v);
    }

    private static String percent(double v) {
        return String.format(Locale.ROOT, "%.1f%%", v * 100);
    }

    private static String csv(String s) {
        if (s == null || s.isEmpty()) return "";
        // a spreadsheet would run a text that starts like this as a formula; the apostrophe makes it a text
        if ("=+-@\t\r".indexOf(s.charAt(0)) >= 0) s = "'" + s;
        if (s.contains(";") || s.contains("\"") || s.contains("\n") || s.contains("\r")) return "\"" + s.replace("\"", "\"\"") + "\"";
        return s;
    }

    private static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;");
    }
}
