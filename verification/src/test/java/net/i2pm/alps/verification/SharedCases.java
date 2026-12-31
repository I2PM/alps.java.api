package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.RdfFormat;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * The test cases of this module as files, for the libraries in other languages: the folder {@code verification} of
 * alps.conformance. The format is described there, in {@code verification/README.md}.
 * <p>
 * The tests here are the source. Run with {@code -Dalps.conformance.export=<folder>}, they write what they verify into that
 * folder, which must be empty; without it nothing is recorded. {@link SharedCasesTest} checks the cases of the suite.
 */
final class SharedCases {

    private static final String EXPORT = System.getProperty("alps.conformance.export");

    /** A test with random models can verify thousands of them; the suite gets the first ones. */
    private static final int RANDOM_CASES = 25;

    private static final Map<PassDocument, String> TEXTS = new IdentityHashMap<>();
    private static final Map<String, Integer> COUNT = new TreeMap<>();
    private static final Set<String> KNOWN = new HashSet<>();

    private SharedCases() { }

    /** Remembers the text of a document, so that a case with it can be written. */
    static synchronized PassDocument loaded(PassDocument document, String turtle) {
        if (EXPORT != null) TEXTS.put(document, turtle);
        return document;
    }

    static synchronized List<VerificationReport> verified(List<PassProcessModel> specifications, PassProcessModel implementation, Mode mode,
                                                          Collection<String> without, List<VerificationReport> reports) {
        if (EXPORT != null) write(specifications, implementation, mode, without, reports);
        return reports;
    }

    private static void write(List<PassProcessModel> specifications, PassProcessModel implementation, Mode mode, Collection<String> without,
                              List<VerificationReport> reports) {
        Method test = currentTest();
        String name = kebab(test.getDeclaringClass().getSimpleName().replaceFirst("Test$", "")) + "/" + kebab(test.getName());
        Map<String, String> files = new TreeMap<>();
        StringBuilder input = new StringBuilder("test ").append(test.getDeclaringClass().getSimpleName()).append('.').append(test.getName())
                .append("\nmode ").append(mode == Mode.STRICT ? "strict" : "open-world").append('\n');
        for (int i = 0; i < specifications.size(); i++) {
            String file = specifications.size() == 1 ? "specification.ttl" : "specification-" + (i + 1) + ".ttl";
            files.put(file, TEXTS.get(specifications.get(i).document()));
            input.append("specification ").append(file).append(' ').append(specifications.get(i).iri()).append('\n');
        }
        files.put("implementation.ttl", TEXTS.get(implementation.document()));
        input.append("implementation implementation.ttl ").append(implementation.iri()).append('\n');
        new TreeSet<>(without).forEach(l -> input.append("without-layer ").append(l).append('\n'));
        files.put("case.txt", input.toString());
        if (!KNOWN.add(name + files)) return;
        int number = COUNT.merge(name, 1, Integer::sum);
        if (number > RANDOM_CASES && isRandom(test)) return;
        files.put("expected.txt", expected(reports));
        files.put("report.txt", text(reports));
        try {
            Path folder = Path.of(EXPORT).resolve("%s-%03d".formatted(name, number));
            Files.createDirectories(folder);
            for (var f : files.entrySet()) Files.writeString(folder.resolve(f.getKey()), f.getValue(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** What every implementation must find: the results, and which rule concerns which elements. */
    static String expected(List<VerificationReport> reports) {
        StringBuilder sb = new StringBuilder();
        for (VerificationReport r : reports) {
            sb.append("report ").append(r.specification().iri()).append(' ').append(r.implementation().iri()).append('\n');
            sb.append("result ").append(r.result().text().replace(' ', '-')).append('\n');
            Set<String> lines = new TreeSet<>();
            for (Finding f : r.findings()) {
                lines.add("finding " + f.severity().text().replace(' ', '-') + " " + f.rule() + " " + f.inSpecification().map(Finding.Element::iri).orElse("-")
                        + " " + f.inImplementation().map(Finding.Element::iri).orElse("-") + "\n");
            }
            lines.forEach(sb::append);
        }
        return sb.toString();
    }

    /** The reports with the messages and example runs of this implementation. */
    static String text(List<VerificationReport> reports) {
        StringBuilder sb = new StringBuilder();
        reports.forEach(sb::append);
        return sb.toString();
    }

    private static Method currentTest() {
        List<Method> found = new ArrayList<>();
        StackWalker.getInstance(StackWalker.Option.RETAIN_CLASS_REFERENCE).forEach(f -> Arrays.stream(f.getDeclaringClass().getDeclaredMethods())
                .filter(m -> m.getName().equals(f.getMethodName()))
                .filter(m -> m.isAnnotationPresent(Test.class) || m.isAnnotationPresent(ParameterizedTest.class)).forEach(found::add));
        return found.getFirst();
    }

    private static boolean isRandom(Method test) {
        return test.isAnnotationPresent(RandomModels.class);
    }

    private static String kebab(String name) {
        return name.replaceAll("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])", "-").toLowerCase(java.util.Locale.ROOT);
    }

    // ---------------------------------------------------------------- reading

    /** Verifies a case of the suite. */
    static List<VerificationReport> verify(Path folder) throws IOException {
        List<PassProcessModel> specifications = new ArrayList<>();
        List<String> without = new ArrayList<>();
        PassProcessModel implementation = null;
        Mode mode = Mode.OPEN_WORLD;
        for (String line : Files.readAllLines(folder.resolve("case.txt"))) {
            String[] part = line.split(" ");
            switch (part[0]) {
                case "test" -> { }
                case "mode" -> mode = part[1].equals("strict") ? Mode.STRICT : Mode.OPEN_WORLD;
                case "specification" -> specifications.add(ModelVerifier.choose(load(folder.resolve(part[1])), part[2]));
                case "implementation" -> implementation = ModelVerifier.choose(load(folder.resolve(part[1])), part[2]);
                case "without-layer" -> without.add(part[1]);
                default -> throw new IOException("Unknown line in " + folder + ": " + line);
            }
        }
        return ModelVerifier.verifyAll(specifications, implementation, mode, without);
    }

    private static PassDocument load(Path file) throws IOException {
        return PassDocument.load(new ByteArrayInputStream(Files.readAllBytes(file)), RdfFormat.TURTLE, "http://example.org/base");
    }
}
