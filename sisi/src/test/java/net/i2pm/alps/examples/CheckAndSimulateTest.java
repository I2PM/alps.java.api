package net.i2pm.alps.examples;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Path;

/** The tutorial docs/CHECK_AND_SIMULATE.md. */
class CheckAndSimulateTest {

    @Test
    void checkAndSimulate() throws IOException, InterruptedException {
        Path docs = Path.of("../docs");
        Tutorial t = new Tutorial(docs.resolve("CHECK_AND_SIMULATE.md"),
                Path.of("../examples/CheckAndSimulate.java"));
        t.showsTheProgramsCode();
        t.showsTheProgramsOutput(docs.resolve("holiday-request.owl").toString());
        t.hasWorkingLinks();
    }
}
