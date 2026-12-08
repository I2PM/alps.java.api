package net.i2pm.alps.sisi;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.RdfFormat;
import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * SiSi on real models: every model that loads must simulate without an exception, give the same result twice, and
 * give sane numbers (sd not negative, min not above mean, mean not above max, chances between 0 and 1).
 * Enable with {@code mvn test -Dalps.realModels="C:\path\to\models"}, the same folder as the library's smoke test.
 */
class RealModelsSiSiTest {

    static final Duration TOLERANCE = Duration.ofMillis(1);

    @TestFactory
    Stream<DynamicTest> realModelsSimulate() throws IOException {
        String dir = System.getProperty("alps.realModels");
        assumeTrue(dir != null && !dir.isBlank(), "set -Dalps.realModels=<folder> to run");
        List<Path> files;
        try (Stream<Path> walk = Files.walk(Path.of(dir))) {
            files = walk.filter(p -> RdfFormat.fromFileName(p).isPresent() && Files.isRegularFile(p)).sorted().toList();
        }
        return files.stream().map(file -> DynamicTest.dynamicTest(file.getFileName().toString(), () -> {
            PassDocument doc;
            try {
                doc = PassDocument.load(file);
            } catch (IOException | RuntimeException e) {
                assumeTrue(false, "does not load: " + e.getMessage());
                return;
            }
            for (PassProcessModel model : doc.processModels()) {
                SimulationResult first = SiSi.run(model);
                SimulationResult second = SiSi.run(model);
                assertEquals(first.report(), second.report(), "not deterministic: " + model.iri());
                for (SubjectResult s : first.subjects()) {
                    if (!s.simulated()) continue;
                    String where = file.getFileName() + " / " + s.name();
                    for (TimeStats t : List.of(s.activeDuration(), s.waitingDuration(), s.waitingUntilActivation(),
                            s.billedDuration())) {
                        assertTrue(!t.standardDeviation().isNegative(), where + ": negative sd " + t);
                        assertTrue(!t.min().minus(t.mean()).minus(TOLERANCE).isPositive(), where + ": min > mean " + t);
                        assertTrue(!t.mean().minus(t.max()).minus(TOLERANCE).isPositive(), where + ": mean > max " + t);
                    }
                    for (double chance : s.endStateChances().values()) {
                        assertTrue(chance >= -1e-9 && chance <= 1 + 1e-9, where + ": chance " + chance);
                    }
                }
            }
        }));
    }
}
