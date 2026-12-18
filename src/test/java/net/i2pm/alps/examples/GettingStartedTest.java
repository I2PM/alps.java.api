package net.i2pm.alps.examples;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Keeps docs/GETTING_STARTED.md true: its code is the program's, and its output is what the program prints. */
class GettingStartedTest {

    private static final Path PROGRAM = Path.of("src/test/java/net/i2pm/alps/examples/GettingStarted.java");
    private static final Path TUTORIAL = Path.of("docs/GETTING_STARTED.md");

    @Test
    void tutorialShowsTheProgramsCode() throws Exception {
        String program = read(PROGRAM);
        String tutorial = read(TUTORIAL);
        Map<String, String> regions = new LinkedHashMap<>();
        Matcher r = Pattern.compile("(?m)^( *)// \\[(\\w+)\\]\\n(.*?)\\n *// \\[/\\2\\]", Pattern.DOTALL).matcher(program);
        while (r.find()) {
            int indent = r.group(1).length();
            regions.put(r.group(2), r.group(3).lines()
                    .map(l -> l.length() >= indent ? l.substring(indent) : l.strip())
                    .reduce((a, b) -> a + "\n" + b).orElse(""));
        }
        Map<String, String> snippets = new LinkedHashMap<>();
        Matcher s = Pattern.compile("<!-- snippet: (\\w+) -->\\n```\\w+\\n(.*?)\\n```", Pattern.DOTALL).matcher(tutorial);
        while (s.find()) {
            snippets.put(s.group(1), s.group(2));
        }
        assertFalse(regions.isEmpty());
        assertEquals(regions.keySet(), snippets.keySet(), "the tutorial shows every part of the program, in order");
        regions.forEach((name, code) -> assertEquals(code, snippets.get(name), "snippet " + name));
    }

    @Test
    void tutorialShowsTheProgramsOutput(@TempDir Path folder) throws Exception {
        Matcher m = Pattern.compile("<!-- output -->\\n```text\\n(.*?)\\n```", Pattern.DOTALL).matcher(read(TUTORIAL));
        assertTrue(m.find());
        PrintStream original = System.out;
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        System.setOut(new PrintStream(out, true, StandardCharsets.UTF_8));
        try {
            GettingStarted.main(new String[] {folder.toString()});
        } finally {
            System.setOut(original);
        }
        assertEquals(m.group(1), out.toString(StandardCharsets.UTF_8).replace("\r\n", "\n").strip());
        assertTrue(Files.exists(folder.resolve("order-process.owl")));
        assertTrue(Files.exists(folder.resolve("order-process.ttl")));
    }

    private static String read(Path file) throws Exception {
        return Files.readString(file, StandardCharsets.UTF_8).replace("\r\n", "\n");
    }
}
