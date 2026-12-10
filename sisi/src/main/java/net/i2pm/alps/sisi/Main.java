package net.i2pm.alps.sisi;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.ValidationReport;

import java.nio.file.Path;

/**
 * The pilot application: checks and simulates the process models of a file.
 * <pre>
 * java net.i2pm.alps.sisi.Main model.owl [--depth N] [--weighted-min-max] [--validate] [--html file] [--csv folder]
 * java net.i2pm.alps.sisi.Main model.owl --check [--depth N] [--validate] [--json]
 * </pre>
 * {@code --check} runs the model check instead of the simulation (depth 2 unless {@code --depth} says otherwise) and
 * prints its findings by section with advice, or with {@code --json} as JSON for programs and agents.
 * {@code --validate} also runs the library's validation (the ontology-based model check) before SiSi.
 * {@code --html} writes an HTML report, {@code --csv} the tables subjects.csv, end-states.csv and findings.csv
 * (with several process models, prefixed by the model's ID).
 */
public final class Main {

    private Main() { }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.err.println("usage: Main <model file> [--depth N] [--weighted-min-max] [--validate]"
                    + " [--html file] [--csv folder]\n       Main <model file> --check [--depth N] [--validate] [--json]");
            System.exit(2);
        }
        SiSiSettings settings = SiSiSettings.defaults();
        boolean validate = false;
        boolean check = false;
        boolean json = false;
        Integer depth = null;
        Path html = null;
        Path csvFolder = null;
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--depth" -> {
                    depth = Integer.parseInt(args[++i]);
                    settings = settings.withMaxRecursionDepth(depth);
                }
                case "--check" -> check = true;
                case "--json" -> json = true;
                case "--weighted-min-max" -> settings = settings.withAbsoluteMinMax(false);
                case "--validate" -> validate = true;
                case "--html" -> html = Path.of(args[++i]);
                case "--csv" -> csvFolder = Path.of(args[++i]);
                default -> {
                    System.err.println("unknown option: " + args[i]);
                    System.exit(2);
                }
            }
        }
        PassDocument doc = PassDocument.load(Path.of(args[0]));
        if (check) {
            ModelCheckOptions options = ModelCheckOptions.defaults();
            if (depth != null) options = options.withDepth(depth);
            if (validate) options = options.withValidation();
            var models = doc.processModels();
            if (json) System.out.print(models.size() == 1 ? "" : "[\n");
            for (int i = 0; i < models.size(); i++) {
                ModelCheckReport report = ModelCheck.run(models.get(i), options);
                System.out.print(json ? report.toJson() + (i < models.size() - 1 ? ",\n" : "") : report.toString());
            }
            if (json && models.size() != 1) System.out.print("]\n");
            return;
        }
        doc.loadIssues().forEach(issue -> System.out.println("load issue: " + issue.message()));
        if (validate) {
            ValidationReport report = doc.validate();
            System.out.println("==== Validation: " + report.errors().size() + " error(s), " + report.warnings().size()
                    + " warning(s)");
            report.issues().forEach(issue -> System.out.println("  " + issue));
        }
        var models = doc.processModels();
        StringBuilder pages = new StringBuilder();
        for (PassProcessModel model : models) {
            String name = model.id().orElse(model.iri());
            System.out.println("==== SiSi: " + name);
            SimulationResult result = SiSi.run(model, settings);
            System.out.println(result.report());
            if (csvFolder != null) {
                java.nio.file.Files.createDirectories(csvFolder);
                String prefix = models.size() > 1 ? safe(name) + "-" : "";
                java.nio.file.Files.writeString(csvFolder.resolve(prefix + "subjects.csv"), Reports.subjectsCsv(result));
                java.nio.file.Files.writeString(csvFolder.resolve(prefix + "end-states.csv"), Reports.endStatesCsv(result));
                java.nio.file.Files.writeString(csvFolder.resolve(prefix + "findings.csv"), Reports.findingsCsv(result));
                System.out.println("CSV written to " + csvFolder.toAbsolutePath());
            }
            if (html != null) {
                pages.append(Reports.html(result, "SiSi: " + model.label().orElse(name)));
            }
        }
        if (html != null) {
            java.nio.file.Files.writeString(html, pages.toString());
            System.out.println("HTML report written to " + html.toAbsolutePath());
        }
    }

    private static String safe(String name) {
        String local = name.substring(Math.max(name.lastIndexOf('#'), name.lastIndexOf('/')) + 1);
        return local.replaceAll("[^A-Za-z0-9_-]", "_");
    }
}
