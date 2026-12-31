package net.i2pm.alps.verification;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * The verification cases of alps.conformance, which all libraries share. The suite is found through the environment
 * variable ALPS_CONFORMANCE, else next to this repository; without it the test is skipped.
 */
class SharedCasesTest {

    @TestFactory
    Stream<DynamicTest> cases() throws IOException {
        String suite = System.getenv("ALPS_CONFORMANCE");
        Path cases = (suite == null || suite.isEmpty() ? Path.of("..", "..", "alps.conformance") : Path.of(suite)).resolve("verification/cases");
        assumeTrue(Files.isDirectory(cases), "alps.conformance with verification cases not found: " + cases.toAbsolutePath().normalize());
        List<Path> folders;
        try (Stream<Path> walk = Files.walk(cases, 2)) {
            folders = walk.filter(f -> Files.exists(f.resolve("case.txt"))).sorted().toList();
        }
        return folders.stream().map(f -> DynamicTest.dynamicTest(cases.relativize(f).toString().replace('\\', '/'), () -> {
            List<VerificationReport> reports = SharedCases.verify(f);
            assertEquals(Files.readString(f.resolve("expected.txt")), SharedCases.expected(reports), SharedCases.text(reports));
            assertEquals(Files.readString(f.resolve("report.txt")), SharedCases.text(reports));
        }));
    }
}
