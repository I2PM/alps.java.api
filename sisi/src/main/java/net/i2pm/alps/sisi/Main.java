package net.i2pm.alps.sisi;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.ValidationReport;

import java.nio.file.Path;

/**
 * The pilot application: checks and simulates the process models of a file.
 * <pre>
 * java net.i2pm.alps.sisi.Main model.owl [--depth N] [--weighted-min-max] [--validate]
 * </pre>
 * {@code --validate} also runs the library's validation (the ontology-based model check) before SiSi.
 */
public final class Main {

    private Main() { }

    public static void main(String[] args) throws Exception {
        if (args.length == 0) {
            System.err.println("usage: Main <model file> [--depth N] [--weighted-min-max] [--validate]");
            System.exit(2);
        }
        SiSiSettings settings = SiSiSettings.defaults();
        boolean validate = false;
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--depth" -> settings = settings.withMaxRecursionDepth(Integer.parseInt(args[++i]));
                case "--weighted-min-max" -> settings = settings.withAbsoluteMinMax(false);
                case "--validate" -> validate = true;
                default -> {
                    System.err.println("unknown option: " + args[i]);
                    System.exit(2);
                }
            }
        }
        PassDocument doc = PassDocument.load(Path.of(args[0]));
        doc.loadIssues().forEach(issue -> System.out.println("load issue: " + issue.message()));
        if (validate) {
            ValidationReport report = doc.validate();
            System.out.println("==== Validation: " + report.errors().size() + " error(s), " + report.warnings().size()
                    + " warning(s)");
            report.issues().forEach(issue -> System.out.println("  " + issue));
        }
        for (PassProcessModel model : doc.processModels()) {
            System.out.println("==== SiSi: " + model.id().orElse(model.iri()));
            System.out.println(SiSi.run(model, settings).report());
        }
    }
}
