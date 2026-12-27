package net.i2pm.alps.examples;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertTrue;

/** The tutorials in docs/ (CHECK_AND_SIMULATE.md is tested in sisi/). */
class TutorialsTest {

    private static final Path PROGRAMS = Path.of("examples");

    @TempDir
    Path folder;

    @Test
    void gettingStarted() throws IOException, InterruptedException {
        Tutorial t = new Tutorial(Path.of("docs/GETTING_STARTED.md"), PROGRAMS.resolve("GettingStarted.java"));
        t.showsTheProgramsCode();
        t.showsTheProgramsOutput(folder.toString());
        t.hasWorkingLinks();
        assertTrue(Files.exists(folder.resolve("order-process.owl")));
        assertTrue(Files.exists(folder.resolve("order-process.ttl")));
    }

    @Test
    void workingTogether() throws IOException, InterruptedException {
        Tutorial t = new Tutorial(Path.of("docs/WORKING_TOGETHER.md"), PROGRAMS.resolve("WorkingTogether.java"));
        t.showsTheProgramsCode();
        t.showsTheProgramsOutput(folder.toString());
        t.hasWorkingLinks();
    }
}
