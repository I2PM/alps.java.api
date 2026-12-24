package net.i2pm.alps.api;

import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.MethodSource;

import java.io.IOException;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.util.UUID;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.*;

/**
 * Real triple stores. Set ALPS_SERVERS to their Graph Store Protocol addresses, separated by ';', each optionally
 * followed by |user|password: {@code http://localhost:7878/store;http://localhost:3032/ds/data|user|password}. Every
 * test writes a new graph {@code urn:uuid:...}; use test servers.
 */
@EnabledIfEnvironmentVariable(named = "ALPS_SERVERS", matches = ".+")
class RealServersTest {

    static Stream<String> servers() {
        return Stream.of(System.getenv("ALPS_SERVERS").split(";")).filter(s -> !s.isBlank());
    }

    static HttpLocation newGraph(String server) {
        String[] parts = server.strip().split("\\|");
        HttpLocation graph = HttpLocation.graph(parts[0], "urn:uuid:" + UUID.randomUUID());
        return parts.length == 3 ? graph.credentials(Credentials.basic(parts[1], parts[2])) : graph;
    }

    @ParameterizedTest
    @MethodSource("servers")
    void savesMergesAndNoticesChanges(String server) throws IOException {
        HttpLocation graph = newGraph(server);
        assertThrows(NoSuchFileException.class, () -> PassDocument.open(graph));
        PassDocument model = PassDocument.load(Path.of("src/test/resources/models/order-process.ttl"));
        model.saveAs(graph);
        PassDocument mine = PassDocument.open(graph);
        assertEquals(model.elements(PassElement.class).size(), mine.elements(PassElement.class).size());
        assertEquals(model.validate().issues(), mine.validate().issues());

        // Saving again and again, with values a store may rewrite
        PassProcessModel m = mine.processModels().get(0);
        String duration = net.i2pm.alps.vocab.Alps.hasSimpleSimDurationMeanValue;
        for (String value : new String[] {"PT0H30M", "PT90M", "P1DT"}) {
            m.setValue(duration, value, "http://www.w3.org/2001/XMLSchema#dayTimeDuration");
            m.setLabel("läbel €😀 \"" + value + "\"\n", "de-at");
            mine.save();
        }
        PassDocument other = PassDocument.open(graph);
        assertEquals("läbel €😀 \"P1DT\"\n", other.processModels().get(0).labels().get("de-AT"));
        other.processModels().get(0).setLabel("Other", "fr");
        other.save();
        m.setLabel("Mine", "nl");
        assertThrows(ConcurrentChangeException.class, mine::save);
        PassMerge.Result r = mine.mergeWithStored();
        assertTrue(r.clean(), r.conflicts().toString());
        r.merged().save();
        PassProcessModel end = PassDocument.open(graph).processModels().get(0);
        assertEquals("Mine", end.labels().get("nl"));
        assertEquals("Other", end.labels().get("fr"));
    }

    @ParameterizedTest
    @MethodSource("servers")
    void wrongLoginsAreRefused(String server) {
        if (!server.contains("|")) return;
        HttpLocation graph = HttpLocation.graph(server.split("\\|")[0], "urn:x-none");
        for (HttpLocation l : new HttpLocation[] {graph, graph.credentials(Credentials.basic("nobody", "wrong"))}) {
            IOException e = assertThrows(IOException.class, () -> PassDocument.open(l));
            assertTrue(e.getMessage().contains("login"), e.getMessage());
        }
    }
}
