package net.i2pm.alps.examples;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Keeps a tutorial true: its code is its program's, and every output it shows is what the program prints. */
record Tutorial(Path page, Path program) {

    /** The snippets are the program's {@code // [name]} parts, all of them, in the same order. */
    void showsTheProgramsCode() throws IOException {
        Map<String, String> parts = new LinkedHashMap<>();
        Matcher p = Pattern.compile("(?m)^( *)// \\[(\\w+)\\]\\n(.*?)\\n *// \\[/\\2\\]", Pattern.DOTALL).matcher(read(program));
        while (p.find()) {
            int indent = p.group(1).length();
            parts.put(p.group(2), p.group(3).lines()
                    .map(l -> l.length() >= indent ? l.substring(indent) : l.strip())
                    .reduce((a, b) -> a + "\n" + b).orElse(""));
        }
        Map<String, String> snippets = new LinkedHashMap<>();
        Matcher s = Pattern.compile("<!-- snippet: (\\w+) -->\\n```\\w+\\n(.*?)\\n```", Pattern.DOTALL).matcher(read(page));
        while (s.find()) snippets.put(s.group(1), s.group(2));
        assertFalse(parts.isEmpty());
        assertEquals(List.copyOf(parts.keySet()), List.copyOf(snippets.keySet()));
        parts.forEach((name, code) -> assertEquals(code, snippets.get(name), "snippet " + name));
    }

    /** The complete output, and the piece shown after a snippet ("..." stands for left out lines at its end). */
    void showsTheProgramsOutput(String... arguments) throws IOException, InterruptedException {
        String text = read(page);
        Matcher all = Pattern.compile("<!-- output -->\\n```text\\n(.*?)\\n```", Pattern.DOTALL).matcher(text);
        assertTrue(all.find());
        // Started as the tutorial says: java -cp <the library> <the program> <its arguments>
        List<String> command = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
                "-Dstdout.encoding=UTF-8", "-cp", System.getProperty("java.class.path"), program.toString()));
        command.addAll(List.of(arguments));
        Path errors = Files.createTempFile("tutorial", ".txt");
        Process process = new ProcessBuilder(command).redirectError(errors.toFile()).start();
        String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).replace("\r\n", "\n").strip();
        assertEquals(0, process.waitFor(), Files.readString(errors));
        Files.delete(errors);
        assertEquals(all.group(1), output);
        Matcher piece = Pattern.compile("```java\\n[^`]*?\\n```\\n\\n```text\\n(.*?)\\n```", Pattern.DOTALL).matcher(text);
        int pieces = 0;
        while (piece.find()) {
            String shown = piece.group(1).replaceFirst("\\n *\\.\\.\\.$", "");
            assertTrue(("\n" + output + "\n").contains("\n" + shown + "\n"), shown);
            pieces++;
        }
        assertTrue(pieces > 0);
    }

    /** Links to files of the repository lead somewhere. */
    void hasWorkingLinks() throws IOException {
        Matcher link = Pattern.compile("\\]\\((?!https?:|#)([^)#]+)").matcher(read(page));
        while (link.find()) {
            assertTrue(Files.exists(page.resolveSibling(link.group(1)).normalize()), page + ": " + link.group(1));
        }
    }

    private static String read(Path file) throws IOException {
        return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
