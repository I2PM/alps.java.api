package net.i2pm.alps.api;

import org.junit.jupiter.api.DynamicTest;
import org.junit.jupiter.api.TestFactory;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

/**
 * Optional: loads every model file under a folder of real-world models that is not part of the repository.
 * <p>
 * Enable with {@code mvn test -Dalps.realModels="C:\path\to\models"}. Each file must load, contain at least
 * one process model, and every element must get a view without errors.
 */
class RealModelsSmokeTest {

    @TestFactory
    Stream<DynamicTest> realModelsLoad() throws IOException {
        String dir = System.getProperty("alps.realModels");
        assumeTrue(dir != null && !dir.isBlank(), "set -Dalps.realModels=<folder> to run");
        List<Path> files;
        try (Stream<Path> walk = Files.walk(Path.of(dir))) {
            files = walk.filter(p -> RdfFormat.fromFileName(p).isPresent() && Files.isRegularFile(p)).sorted().toList();
        }
        return files.stream().map(file -> DynamicTest.dynamicTest(file.getFileName().toString(), () -> {
            PassDocument doc = PassDocument.load(file);
            List<PassProcessModel> models = doc.processModels();
            assertFalse(models.isEmpty(), "no PASSProcessModel in " + file);
            int elements = doc.elements(PassElement.class).size();
            // Walk the typed API over everything, and count how much of the communication it resolves.
            java.util.Map<Subject.Kind, Integer> kinds = new java.util.TreeMap<>();
            int communication = 0, resolved = 0, orphanStates = 0;
            for (PassProcessModel m : models) {
                for (Subject s : m.subjects()) {
                    kinds.merge(s.kind(), 1, Integer::sum);
                    s.extendedSubject();
                    for (SubjectBehavior b : s.behaviors()) {
                        b.kind();
                        b.endStates();
                        for (State st : b.states()) {
                            st.kind();
                            if (st.behavior().isEmpty()) orphanStates++;
                        }
                        for (Transition t : b.transitions()) {
                            t.alpsType();
                            t.source();
                            t.target();
                            if (t.kind() == Transition.Kind.SEND || t.kind() == Transition.Kind.RECEIVE) {
                                communication++;
                                if (t.messageType().isPresent() && t.partner().isPresent()) resolved++;
                            }
                        }
                    }
                }
            }
            // The snapshot copies what the views see, and its communication resolves the same
            int snapshotStates = 0, snapshotResolved = 0;
            for (PassProcessModel m : models) {
                net.i2pm.alps.snapshot.ProcessSnapshot snap = m.snapshot();
                for (State st : m.elements(State.class)) {
                    assertTrue(snap.element(st.iri(), net.i2pm.alps.snapshot.StateSnapshot.class).isPresent()
                            || snap.element(st.iri()).isPresent(), "state missing from the snapshot: " + st.iri());
                }
                for (var subject : snap.subjects()) {
                    for (var b : subject.behaviors()) {
                        snapshotStates += b.states().size();
                        snapshotResolved += (int) b.transitions().stream()
                                .filter(t -> t.messageType().isPresent() && t.partner().isPresent()).count();
                    }
                }
            }
            assertEquals(resolved, snapshotResolved, "resolved send/receive transitions in the snapshot of " + file);
            System.out.printf("    snapshot states=%d%n", snapshotStates);
            System.out.printf("    subject kinds=%s send/receive transitions=%d with message and partner=%d"
                    + " states without behavior=%d%n", kinds, communication, resolved, orphanStates);
            String issues = doc.loadIssues().stream()
                    .collect(java.util.stream.Collectors.groupingBy(LoadIssue::kind, java.util.TreeMap::new,
                            java.util.stream.Collectors.counting()))
                    .toString();
            System.out.printf("%-60s models=%d subjects=%d elements=%d issues=%s%n", file.getFileName(), models.size(),
                    models.stream().mapToInt(m -> m.subjects().size()).sum(), elements, issues);
            doc.loadIssues().stream().filter(i -> i.kind() == LoadIssue.Kind.LITERAL_INVALID).limit(3)
                    .forEach(i -> System.out.println("    " + i.message()));
        }));
    }

}
