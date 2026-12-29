package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The command line tool.
 * <pre>
 * java -jar alps-verification-&lt;version&gt;-cli.jar specification.owl [further specifications] implementation.owl
 *      [--spec-model name] [--impl-model name] [--without-layer name] [--strict] [--json]
 * </pre>
 * The model names (IRI, ID or label) are only needed for files with several models. {@code --without-layer} can be given
 * several times, and {@code --spec-model} too if several models of the files are specifications. Exit codes: 0 valid, 1 not valid,
 * 3 not fully checked, 2 wrong use or unreadable file.
 */
public final class Main {

    private Main() { }

    public static void main(String[] args) {
        System.exit(run(args));
    }

    static int run(String[] args) {
        List<String> files = new ArrayList<>();
        List<String> specModels = new ArrayList<>();
        String implModel = null;
        Mode mode = Mode.OPEN_WORLD;
        boolean asJson = false;
        List<String> without = new ArrayList<>();
        for (int i = 0; i < args.length; i++) {
            switch (args[i]) {
                case "--strict" -> mode = Mode.STRICT;
                case "--json" -> asJson = true;
                case "--spec-model", "--impl-model" -> {
                    if (i + 1 == args.length) return usage("missing name after " + args[i]);
                    if (args[i].equals("--spec-model")) specModels.add(args[++i]);
                    else implModel = args[++i];
                }
                case "--without-layer" -> {
                    if (i + 1 == args.length) return usage("missing name after " + args[i]);
                    without.add(args[++i]);
                }
                default -> {
                    if (args[i].startsWith("--")) return usage("unknown argument: " + args[i]);
                    files.add(args[i]);
                }
            }
        }
        boolean json = asJson;
        if (files.size() < 2) return usage("two files are needed");
        List<VerificationReport> reports;
        try {
            Map<String, PassDocument> documents = new LinkedHashMap<>();
            for (String f : files) if (!documents.containsKey(f)) documents.put(f, PassDocument.open(f));
            List<PassDocument> specs = files.subList(0, files.size() - 1).stream().distinct().map(documents::get).toList();
            reports = ModelVerifier.verifyAll(specifications(specs, specModels),
                    ModelVerifier.choose(documents.get(files.getLast()), implModel), mode, without);
        } catch (IOException | RuntimeException e) {
            System.err.println(e.getMessage() == null ? e.toString() : e.getMessage());
            return 2;
        }
        List<String> texts = reports.stream().map(r -> json ? r.toJson().stripTrailing() : r.toString().stripTrailing()).toList();
        System.out.println(texts.size() == 1 ? texts.getFirst() : json ? "[" + String.join(",\n", texts) + "]" : String.join("\n\n", texts));
        // The worst result counts.
        if (reports.stream().anyMatch(r -> r.result() == VerificationReport.Result.NOT_VALID)) return 1;
        return reports.stream().allMatch(r -> r.result() == VerificationReport.Result.VALID) ? 0 : 3;
    }

    /** The named models of the files; a file with only one model needs no name. */
    private static List<PassProcessModel> specifications(List<PassDocument> documents, List<String> names) {
        if (documents.size() == 1 && names.size() < 2) {
            return List.of(ModelVerifier.choose(documents.getFirst(), names.isEmpty() ? null : names.getFirst()));
        }
        Set<PassProcessModel> result = new LinkedHashSet<>();
        Set<String> unused = new LinkedHashSet<>(names);
        for (PassDocument d : documents) {
            int before = result.size();
            for (String name : names) {
                if (d.processModels().stream().noneMatch(m -> name.equals(m.iri()) || name.equals(m.id().orElse(null))
                        || m.labels().containsValue(name))) continue;
                result.add(ModelVerifier.choose(d, name));
                unused.remove(name);
            }
            if (result.size() == before) result.add(ModelVerifier.choose(d, null));
        }
        if (!unused.isEmpty()) throw new IllegalArgumentException("No such process model: " + unused);
        return List.copyOf(result);
    }

    private static int usage(String problem) {
        System.err.println(problem + "\nusage: <specification file> [further specification files] <implementation file> [--spec-model name]"
                + " [--impl-model name] [--without-layer name] [--strict] [--json]");
        return 2;
    }
}
