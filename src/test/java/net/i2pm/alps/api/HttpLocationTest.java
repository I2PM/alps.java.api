package net.i2pm.alps.api;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Models on a server, against a small imitation of a triple store (Graph Store Protocol) that can misbehave. */
class HttpLocationTest {

    static final String GRAPH = "http://example.org/m?a=b&c#x y";

    HttpServer server;
    String base;
    /** Stored models as N-Triples lines, by request URI. */
    final Map<String, List<String>> models = Collections.synchronizedMap(new HashMap<>());
    final List<String> requests = Collections.synchronizedList(new ArrayList<>());
    boolean etags;
    String login;              // the Authorization header it wants
    int putStatus = 204;
    Runnable beforePut = () -> { };
    Runnable afterPut = () -> { };
    boolean rewritesValues;
    Map<String, String> plainFiles = new HashMap<>();
    final AtomicInteger version = new AtomicInteger();

    @BeforeEach
    void start() throws IOException {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", this::handle);
        server.start();
        base = "http://localhost:" + server.getAddress().getPort();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    void handle(HttpExchange x) throws IOException {
        String key = x.getRequestURI().toString();
        byte[] body = x.getRequestBody().readAllBytes();
        String auth = x.getRequestHeaders().getFirst("Authorization");
        requests.add(x.getRequestMethod() + " " + key + (auth == null ? "" : " [login]"));
        if (key.startsWith("/moved")) {
            x.getResponseHeaders().set("Location", base + key.substring(6));
            answer(x, 307, null, "");
        } else if (login != null && !login.equals(auth)) {
            answer(x, 401, "text/html", "<html>login</html>");
        } else if (x.getRequestMethod().equals("PUT")) {
            beforePut.run();
            String expected = x.getRequestHeaders().getFirst("If-Match");
            if (expected != null && !expected.equals(etag(key))) {
                answer(x, 412, "text/plain", "changed");
            } else if (putStatus != 204) {
                answer(x, putStatus, "text/plain", "disk\nfull");
            } else {
                put(key, body, x.getRequestHeaders().getFirst("Content-Type"));
                answer(x, 204, null, "");
            }
        } else if (plainFiles.containsKey(key)) {
            answer(x, 200, "text/plain; charset=utf-8", plainFiles.get(key));
        } else if (models.containsKey(key)) {
            if (etags) x.getResponseHeaders().set("ETag", etag(key));
            List<String> lines = new ArrayList<>(models.get(key));
            Collections.shuffle(lines);    // a triple store keeps no order
            answer(x, 200, "application/n-triples", String.join("\n", lines) + "\n");
        } else {
            answer(x, 404, "text/plain", "no such graph");
        }
    }

    static void answer(HttpExchange x, int status, String type, String text) throws IOException {
        byte[] bytes = text.getBytes(StandardCharsets.UTF_8);
        if (type != null) x.getResponseHeaders().set("Content-Type", type);
        x.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        if (bytes.length > 0) x.getResponseBody().write(bytes);
        x.close();
    }

    String etag(String key) {
        return models.containsKey(key) ? "\"" + models.get(key).hashCode() + "\"" : "\"none\"";
    }

    void put(String key, byte[] body, String type) throws IOException {
        assertEquals("text/turtle; charset=utf-8", type);
        PassDocument doc = PassDocument.load(new ByteArrayInputStream(body), RdfFormat.TURTLE, "http://example.org/m");
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        doc.save(out, RdfFormat.N_TRIPLES, SaveOptions.defaults().linksAsStated());
        String lines = out.toString(StandardCharsets.UTF_8).strip();
        if (rewritesValues) {   // as Oxigraph does
            lines = lines.replace("\"PT0H30M\"", "\"PT30M\"").replace("XMLSchema#positiveInteger", "XMLSchema#integer");
        }
        models.put(key, Arrays.asList(lines.split("\n")));
        afterPut.run();
    }

    HttpLocation graph() {
        return HttpLocation.graph(base + "/ds/data", GRAPH);
    }

    PassDocument stored() throws IOException {
        PassDocument doc = PassDocument.create("http://example.org/m");
        doc.createProcessModel("M").createLayer("L").createSubject("Customer").setLabel("Customer", "en");
        doc.saveAs(graph());
        requests.clear();
        return doc;
    }

    static Subject customer(PassDocument doc) {
        return doc.elementById("Customer", Subject.class).orElseThrow();
    }

    @Test
    void opensEditsAndSavesBack() throws IOException {
        PassDocument first = stored();
        String address = graph().name();
        assertEquals(base + "/ds/data?graph=http%3A%2F%2Fexample.org%2Fm%3Fa%3Db%26c%23x%20y", address);
        PassDocument doc = PassDocument.open(address);       // the address alone, as in a configuration file
        assertEquals(first.contentHash(), doc.contentHash());
        doc.save();
        assertEquals(1, requests.size(), "nothing to save: no request but the one of open");
        customer(doc).setLabel("Client", "en");
        doc.save();
        customer(doc).setLabel("Kunde", "de");
        doc.save();
        assertEquals("Client", customer(PassDocument.open(address)).labels().get("en"));
        assertEquals("Kunde", customer(PassDocument.open(address)).labels().get("de"));
    }

    @Test
    void neverOverwritesTheChangesOfOthers() throws IOException {
        for (boolean withEtags : new boolean[] {false, true}) {
            etags = withEtags;
            stored();
            PassDocument mine = PassDocument.open(graph());
            PassDocument other = PassDocument.open(graph());
            customer(other).setLabel("Kunde", "de");
            other.save();
            customer(mine).setLabel("Client", "en");
            requests.clear();
            assertThrows(ConcurrentChangeException.class, mine::save);
            assertTrue(requests.stream().noneMatch(r -> r.startsWith("PUT")), requests.toString());
            PassMerge.Result r = mine.mergeWithStored();
            assertTrue(r.clean(), r.conflicts().toString());
            r.merged().save();
            assertEquals(Map.of("en", "Client", "de", "Kunde"), customer(PassDocument.open(graph())).labels());
        }
    }

    @Test
    void anEtagClosesTheGapBetweenCheckAndWrite() throws IOException {
        etags = true;
        stored();
        PassDocument mine = PassDocument.open(graph());
        customer(mine).setLabel("Client", "en");
        String key = models.keySet().iterator().next();
        beforePut = () -> {   // someone else saves after the check, right before the write
            List<String> changed = new ArrayList<>(models.get(key));
            changed.add("<http://example.org/m#Customer> <http://www.w3.org/2000/01/rdf-schema#comment> \"" + version.incrementAndGet() + "\" .");
            models.put(key, changed);
        };
        assertThrows(ConcurrentChangeException.class, mine::save);
        assertTrue(String.join("\n", models.get(key)).contains("#comment"), "the other change is still there");
        beforePut = () -> { };
        mine.mergeWithStored().merged().save();
        assertEquals("Client", customer(PassDocument.open(graph())).label().orElseThrow());
    }

    @Test
    void valuesRewrittenByTheServerAreNotAChange() throws IOException {
        rewritesValues = true;
        stored();
        PassDocument doc = PassDocument.open(graph());
        String duration = net.i2pm.alps.vocab.Alps.hasSimpleSimDurationMeanValue;
        customer(doc).setValue(duration, "PT0H30M", "http://www.w3.org/2001/XMLSchema#dayTimeDuration");
        doc.save();
        assertEquals("PT0H30M", customer(doc).value(duration).orElseThrow(), "the document itself stays as it is");
        customer(doc).setLabel("Client", "en");
        doc.save();
        assertEquals("PT30M", customer(PassDocument.open(graph())).value(duration).orElseThrow());

        // But a change by someone else right after the write is one, and the next save notices it
        String key = models.keySet().iterator().next();
        afterPut = () -> {
            List<String> changed = new ArrayList<>(models.get(key));
            changed.add("<http://example.org/m#Customer> <http://www.w3.org/2000/01/rdf-schema#comment> \"other\" .");
            models.put(key, changed);
        };
        customer(doc).setLabel("Buyer", "en");
        doc.save();
        afterPut = () -> { };
        customer(doc).setLabel("Kunde", "de");
        assertThrows(ConcurrentChangeException.class, doc::save);
        doc.mergeWithStored().merged().save();
        assertTrue(String.join("\n", models.get(key)).contains("#comment"));
    }

    @Test
    void missingAndDeletedModels() throws IOException {
        assertThrows(NoSuchFileException.class, () -> PassDocument.open(graph()));
        stored();
        PassDocument doc = PassDocument.open(graph());
        customer(doc).setLabel("Client", "en");
        models.clear();
        assertThrows(ConcurrentChangeException.class, doc::save);
        assertThrows(NoSuchFileException.class, doc::mergeWithStored);
        doc.saveAs(doc.location().orElseThrow());
        assertEquals("Client", customer(PassDocument.open(graph())).label().orElseThrow());
    }

    @Test
    void loginsAreSentAndProtected() throws IOException {
        stored();
        login = "Basic " + java.util.Base64.getEncoder().encodeToString("müller:geheim".getBytes(StandardCharsets.UTF_8));
        IOException refused = assertThrows(IOException.class, () -> PassDocument.open(graph()));
        assertTrue(refused.getMessage().contains("login") && refused.getMessage().contains("401"), refused.getMessage());
        HttpLocation known = graph().credentials(Credentials.basic("müller", "geheim"));
        PassDocument doc = PassDocument.open(known);
        customer(doc).setLabel("Client", "en");
        doc.save();
        IOException wrong = assertThrows(IOException.class,
                () -> PassDocument.open(graph().credentials(Credentials.bearer("secret-token"))));
        assertFalse(wrong.toString().contains("secret-token"));
        assertFalse(known.toString().contains("geheim"));

        // Asked for with every request, so a token can be renewed
        AtomicInteger asked = new AtomicInteger();
        PassDocument renewed = PassDocument.open(graph().credentials(() -> {
            asked.incrementAndGet();
            return login;
        }));
        customer(renewed).setLabel("Kunde", "de");
        renewed.save();
        assertEquals(2, asked.get());

        // Never over plain HTTP to another computer, and not in an address
        requests.clear();
        HttpLocation elsewhere = HttpLocation.at("http://models.example.org/m.ttl").credentials(Credentials.bearer("t"));
        IOException plain = assertThrows(IOException.class, () -> PassDocument.open(elsewhere));
        assertTrue(plain.getMessage().contains("plain HTTP"), plain.getMessage());
        for (String address : List.of("https://user:geheim@example.org/m.ttl", "https://user:gehe im@example.org/m.ttl",
                "https://user:gehe/im@example.org/m", "https://user:gehe#im@example.org/m", "https:/user:geheim@example.org/m")) {
            IllegalArgumentException inAddress = assertThrows(IllegalArgumentException.class, () -> ModelLocation.of(address));
            assertFalse(inAddress.getMessage().contains("gehe"), inAddress.getMessage());
        }
        assertThrows(IllegalArgumentException.class, () -> Credentials.basic("a:b", "c"));
        // A token read from a file, with its line break
        Throwable token = assertThrows(IOException.class,
                () -> PassDocument.open(graph().credentials(Credentials.bearer("geheim\n"))));
        for (Throwable t = token; t != null; t = t.getCause()) assertFalse(t.toString().contains("geheim"), t.toString());
    }

    @Test
    void redirectsAreFollowedOnlyWithoutLogin() throws IOException {
        stored();
        String moved = base + "/moved" + graph().name().substring(base.length());
        assertEquals("Customer", customer(PassDocument.open(moved)).label().orElseThrow());
        requests.clear();
        IOException e = assertThrows(IOException.class,
                () -> PassDocument.open(HttpLocation.at(moved).credentials(Credentials.bearer("t"))));
        assertTrue(e.getMessage().contains("another address"), e.getMessage());
        assertEquals(1, requests.size(), requests.toString());
        // Writing is never redirected
        PassDocument doc = PassDocument.open(moved);
        customer(doc).setLabel("Client", "en");
        assertThrows(IOException.class, doc::save);
        assertTrue(doc.hasUnsavedChanges());
    }

    @Test
    void serverErrorsAreExplained() throws IOException {
        stored();
        PassDocument doc = PassDocument.open(graph());
        customer(doc).setLabel("Client", "en");
        putStatus = 500;
        IOException e = assertThrows(IOException.class, doc::save);
        assertTrue(e.getMessage().contains("HTTP 500") && e.getMessage().endsWith("disk full"), e.getMessage());
        assertTrue(doc.hasUnsavedChanges());
        putStatus = 204;
        doc.save();
        assertFalse(doc.hasUnsavedChanges());
        plainFiles.put("/page", "<html><body>Welcome</body></html>");
        assertThrows(IOException.class, () -> PassDocument.open(base + "/page"));
        server.stop(0);
        IOException off = assertThrows(IOException.class, () -> PassDocument.open(graph()));
        assertTrue(off.getMessage().startsWith("No answer from "), off.getMessage());
    }

    @Test
    void readsModelFilesFromAnyServer() throws IOException {
        // Servers of plain files send "text/plain": the name tells the format, as for a file
        PassDocument doc = stored();
        for (String name : List.of("/a/model.ttl", "/a/model.owl", "/a/model.nt", "/a/model.jsonld")) {
            RdfFormat format = RdfFormat.fromFileName(java.nio.file.Path.of(name)).orElseThrow();
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out, format);
            plainFiles.put(name + "?raw=1", out.toString(StandardCharsets.UTF_8));
            assertEquals(doc.contentHash(), PassDocument.open(base + name + "?raw=1").contentHash(), name);
        }
        plainFiles.put("/a/m%C3%B6del.nt", plainFiles.get("/a/model.nt?raw=1"));
        assertEquals(doc.contentHash(), PassDocument.open(base + "/a/m\u00F6del.nt").contentHash(), "sent percent-encoded");
        assertEquals(RdfFormat.RDF_XML, HttpLocation.at("https://example.org/model.owl").format());
        assertEquals(RdfFormat.CANONICAL_TURTLE, HttpLocation.at("https://example.org/model.ttl").format());
        assertEquals(RdfFormat.CANONICAL_TURTLE, HttpLocation.graph("https://example.org/data.owl", "http://x/y").format());
        assertEquals(RdfFormat.N_TRIPLES, graph().format(RdfFormat.N_TRIPLES).format());
        assertTrue(HttpLocation.graph("https://example.org/sparql?ds=1", "http://x/y").name()
                .endsWith("/sparql?ds=1&graph=http%3A%2F%2Fx%2Fy"));
        for (String bad : List.of("https://", "https:///m.ttl", "https://example.org/a b", "https://example.org/m#part", "ftp://example.org/m")) {
            assertThrows(IllegalArgumentException.class, () -> HttpLocation.at(bad), bad);
        }
    }
}
