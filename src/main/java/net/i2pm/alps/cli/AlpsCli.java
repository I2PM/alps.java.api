package net.i2pm.alps.cli;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassMerge;
import net.i2pm.alps.api.RdfFormat;
import net.i2pm.alps.api.SaveOptions;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * The command line of the library: {@code java -jar alps-java-api-<version>-all.jar <command> ...}.
 * <pre>
 * convert IN OUT [--format F] [--links-as-stated]   converts a model; F: rdfxml, turtle, canonical, ntriples, jsonld
 *                                                    (default: from OUT's extension); OUT "-" writes to the console
 * hash FILE...                                      prints each file's content hash and name
 * merge BASE OURS THEIRS [--output OUT] [--path P] [--format F]
 *                                                    three-way merge; writes OURS (or OUT), conflicts on stderr
 * </pre>
 * The exit code is 0 on success, 1 if a file could not be read or written, and 2 for wrong arguments. Lines end with
 * a line feed on every system, as in the other PASS libraries' command lines.
 */
public final class AlpsCli {

    static final String USAGE = """
            Usage:
              convert IN OUT [--format F] [--links-as-stated]
                  Converts a PASS model. F is rdfxml, turtle, canonical, ntriples or jsonld; without --format the
                  format comes from OUT's extension (.owl .rdf .xml .ttl .nt .jsonld .json). OUT "-" writes to the
                  console (then --format is needed). canonical is the Turtle form for git, the same in all PASS
                  libraries.
              hash FILE...
                  Prints each file's content hash (SHA-256 of its canonical form) and its name.
              merge BASE OURS THEIRS [--output OUT] [--path P] [--format F]
                  Merges OURS and THEIRS, two edits of BASE, and writes the result to OURS (or OUT). P is the
                  file's real name, to tell the formats of files without extension (git's merge driver:
                  merge %O %A %B --path %P). The result is written as F, else in the format of P's, OUT's or
                  OURS's extension, where .ttl means canonical Turtle. An empty file is a model without statements.
                  Conflicts are listed on stderr and, in Turtle, as comments at the top of the file.
                  Exit code 0: merged without conflicts; 1: conflicts (the result is still written) or an error.
            """;

    private AlpsCli() {
    }

    public static void main(String[] args) {
        // Without a logging backend on the class path, SLF4J would print a notice on every run; problems that matter
        // here are reported by the command itself. A backend named by the user still wins.
        if (System.getProperty("slf4j.provider") == null) {
            System.setProperty("slf4j.provider", "org.slf4j.helpers.NOP_FallbackServiceProvider");
            System.setProperty("slf4j.internal.verbosity", "ERROR");
        }
        System.exit(run(args, System.out, System.err));
    }

    /** Runs a command and returns the exit code. */
    static int run(String[] args, PrintStream out, PrintStream err) {
        if (args.length == 0 || args[0].equals("--help") || args[0].equals("-h")) {
            (args.length == 0 ? err : out).print(USAGE);
            return args.length == 0 ? 2 : 0;
        }
        try {
            return switch (args[0]) {
                case "convert" -> convert(args, out, err);
                case "hash" -> hash(args, out, err);
                case "merge" -> merge(args, err);
                default -> usage(err, "unknown command: " + args[0]);
            };
        } catch (IOException | RuntimeException e) {
            err.print("Error: " + e.getMessage() + "\n");
            return 1;
        }
    }

    private static int convert(String[] args, PrintStream out, PrintStream err) throws IOException {
        List<String> files = new ArrayList<>();
        RdfFormat format = null;
        SaveOptions options = SaveOptions.defaults();
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--format" -> {
                    if (++i == args.length) return usage(err, "--format needs a value");
                    format = format(args[i]);
                    if (format == null) return usage(err, "unknown format: " + args[i]);
                }
                case "--links-as-stated" -> options = options.linksAsStated();
                default -> {
                    if (args[i].startsWith("--")) return usage(err, "unknown option: " + args[i]);
                    files.add(args[i]);
                }
            }
        }
        if (files.size() != 2) return usage(err, "convert needs IN and OUT");
        boolean console = files.get(1).equals("-");
        if (format == null) {
            if (console) return usage(err, "writing to the console needs --format");
            format = RdfFormat.fromFileName(Path.of(files.get(1))).orElse(null);
            if (format == null) return usage(err, "cannot tell the format from the name " + files.get(1) + "; use --format");
        }
        PassDocument doc = PassDocument.load(Path.of(files.get(0)));
        if (console) {
            ByteArrayOutputStream bytes = new ByteArrayOutputStream();
            doc.save(bytes, format, options);
            out.print(bytes.toString(StandardCharsets.UTF_8));
            out.flush();
        } else {
            doc.save(Path.of(files.get(1)), format, options);
        }
        return 0;
    }

    private static int hash(String[] args, PrintStream out, PrintStream err) throws IOException {
        if (args.length < 2) return usage(err, "hash needs at least one file");
        for (int i = 1; i < args.length; i++) {
            out.print(PassDocument.load(Path.of(args[i])).contentHash() + "  " + args[i] + "\n");
        }
        return 0;
    }

    private static int merge(String[] args, PrintStream err) throws IOException {
        List<String> files = new ArrayList<>();
        String output = null, path = null;
        RdfFormat format = null;
        for (int i = 1; i < args.length; i++) {
            switch (args[i]) {
                case "--output", "--path", "--format" -> {
                    if (i + 1 == args.length) return usage(err, args[i] + " needs a value");
                    String value = args[++i];
                    if (args[i - 1].equals("--output")) output = value;
                    else if (args[i - 1].equals("--path")) path = value;
                    else if ((format = format(value)) == null) return usage(err, "unknown format: " + value);
                }
                default -> {
                    if (args[i].startsWith("--")) return usage(err, "unknown option: " + args[i]);
                    files.add(args[i]);
                }
            }
        }
        if (files.size() != 3) return usage(err, "merge needs BASE, OURS and THEIRS");
        PassDocument base = loadForMerge(files.get(0), path);
        PassDocument ours = loadForMerge(files.get(1), path);
        PassDocument theirs = loadForMerge(files.get(2), path);
        PassMerge.Result result = PassMerge.threeWay(base, ours, theirs);

        Path target = Path.of(output != null ? output : files.get(1));
        if (format == null) {
            for (String name : new String[] {path, output, files.get(1)}) {
                if (name == null) continue;
                RdfFormat byName = RdfFormat.fromFileName(Path.of(name)).orElse(null);
                if (byName != null) {
                    format = byName == RdfFormat.TURTLE ? RdfFormat.CANONICAL_TURTLE : byName;
                    break;
                }
            }
            if (format == null) return usage(err, "cannot tell the output format; use --format or --path");
        }
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        boolean turtle = format == RdfFormat.CANONICAL_TURTLE || format == RdfFormat.TURTLE;
        if (turtle) {
            for (PassMerge.Conflict c : result.conflicts()) {
                bytes.writeBytes(("# merge conflict: " + c.text() + "\n").getBytes(StandardCharsets.UTF_8));
            }
        }
        result.merged().save(bytes, format, SaveOptions.defaults());
        java.nio.file.Files.write(target, bytes.toByteArray());
        for (PassMerge.Conflict c : result.conflicts()) err.print("Conflict: " + c.text() + "\n");
        return result.clean() ? 0 : 1;
    }

    /** Loads a merge input; an empty file is an empty document, a file without extension takes P's format. */
    private static PassDocument loadForMerge(String file, String path) throws IOException {
        Path p = Path.of(file);
        if (java.nio.file.Files.size(p) == 0) {   // no statements at all
            return PassDocument.load(new java.io.ByteArrayInputStream(new byte[0]), RdfFormat.N_TRIPLES, p.toUri().toString());
        }
        if (RdfFormat.fromFileName(p).isPresent() || path == null) return PassDocument.load(p);
        RdfFormat format = RdfFormat.fromFileName(Path.of(path))
                .orElseThrow(() -> new IOException("Cannot tell the RDF format from the name " + path));
        try (java.io.InputStream in = java.nio.file.Files.newInputStream(p)) {
            return PassDocument.load(in, format, Path.of(path).toAbsolutePath().toUri().toString());
        }
    }

    private static RdfFormat format(String name) {
        return switch (name.toLowerCase(Locale.ROOT)) {
            case "rdfxml", "owl" -> RdfFormat.RDF_XML;
            case "turtle", "ttl" -> RdfFormat.TURTLE;
            case "canonical" -> RdfFormat.CANONICAL_TURTLE;
            case "ntriples", "nt" -> RdfFormat.N_TRIPLES;
            case "jsonld" -> RdfFormat.JSON_LD;
            default -> null;
        };
    }

    private static int usage(PrintStream err, String problem) {
        err.print("Error: " + problem + "\n");
        err.print(USAGE);
        return 2;
    }
}
