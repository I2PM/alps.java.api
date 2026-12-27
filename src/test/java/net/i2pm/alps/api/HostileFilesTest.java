package net.i2pm.alps.api;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

/** Files made to do harm are refused quickly and clearly; the conformance suite's models/hostile has more of them. */
@Timeout(30)
class HostileFilesTest {

    private static final String ROOT = "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\""
            + " xmlns:rdfs=\"http://www.w3.org/2000/01/rdf-schema#\" xml:base=\"http://x/m\">";

    private static PassDocument load(String text, RdfFormat format, LoadOptions options) throws IOException {
        return PassDocument.load(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)), format, "http://x/m", options);
    }

    private static void refused(String reason, String text, RdfFormat format) {
        IOException e = assertThrows(IOException.class, () -> load(text, format, LoadOptions.defaults()));
        assertTrue(e.getMessage().startsWith("Not a readable " + format + " document: "), e.getMessage());
        assertTrue(e.getMessage().contains(reason), e.getMessage());
    }

    private static String label(String dtd, String label) {
        return dtd + ROOT + "<rdf:Description rdf:about=\"#A\"><rdfs:label>" + label + "</rdfs:label></rdf:Description></rdf:RDF>";
    }

    @Test
    void entitiesCannotMakeADocumentHuge() {
        StringBuilder dtd = new StringBuilder("<!DOCTYPE rdf:RDF [<!ENTITY a0 \"lol\">");
        for (int i = 1; i <= 15; i++) dtd.append("<!ENTITY a").append(i).append(" \"").append(("&a" + (i - 1) + ";").repeat(10)).append("\">");
        refused("too large", label(dtd + "]>", "&a15;"), RdfFormat.RDF_XML);
        refused("contains itself", label("<!DOCTYPE rdf:RDF [<!ENTITY a \"&a;\">]>", "&a;"), RdfFormat.RDF_XML);
    }

    @Test
    void entitiesThatDoubleWithoutTextAreHarmless() throws Exception {
        StringBuilder dtd = new StringBuilder("<!DOCTYPE rdf:RDF [<!ENTITY a0 \"\">");
        for (int i = 1; i <= 15; i++) dtd.append("<!ENTITY a").append(i).append(" \"").append(("&a" + (i - 1) + ";").repeat(100)).append("\">");
        load(label(dtd + "]>", "x&a15;"), RdfFormat.RDF_XML, LoadOptions.defaults());
    }

    @Test
    void brokenEntityDefinitionsDoNotSlowDownLoading() {
        refused("", "<!DOCTYPE rdf:RDF [" + "<!ENTITY a \"x\" ".repeat(100_000) + "]>" + ROOT + "</rdf:RDF>", RdfFormat.RDF_XML);
        refused("does not end", "<!DOCTYPE rdf:RDF [" + "<!ENTITY a \"x\">".repeat(1000) + ROOT + "</rdf:RDF>", RdfFormat.RDF_XML);
        refused("", ROOT + "<rdf:Description rdf:about=\"" + "&".repeat(1_000_000) + "\"/></rdf:RDF>", RdfFormat.RDF_XML);
    }

    @Test
    void deepNestingIsRefused() {
        int n = 100_000;
        refused("levels deep", ROOT + "<rdf:Description><rdfs:seeAlso>".repeat(n), RdfFormat.RDF_XML);
        refused("levels deep", "<http://x/a> <http://x/p> " + "(".repeat(n), RdfFormat.TURTLE);
        refused("levels deep", "[".repeat(n), RdfFormat.JSON_LD);
    }

    @Test
    void deeplyNestedBlankNodesHaveACanonicalForm() throws Exception {
        StringBuilder chain = new StringBuilder("<http://x/a> <http://x/p> _:b0 .\n");
        for (int i = 0; i < 30_000; i++) chain.append("_:b").append(i).append(" <http://x/p> _:b").append(i + 1).append(" .\n");
        PassDocument doc = load(chain.toString(), RdfFormat.N_TRIPLES, LoadOptions.defaults());
        assertEquals(64, doc.contentHash().length());
        assertThrows(IOException.class, () -> doc.save(new ByteArrayOutputStream(), RdfFormat.TURTLE));
    }

    @Test
    void whatIsSavedCanBeOpenedAgain() throws Exception {
        String list = "<http://x/a> <http://x/p> _:b0 .\n";
        String rdf = "<http://www.w3.org/1999/02/22-rdf-syntax-ns#";
        for (int i = 0; i < 150; i++) {
            list += "_:b" + i + " " + rdf + "first> _:b" + (i + 1) + " .\n_:b" + i + " " + rdf + "rest> " + rdf + "nil> .\n";
        }
        PassDocument doc = load(list, RdfFormat.N_TRIPLES, LoadOptions.defaults());
        for (RdfFormat format : RdfFormat.values()) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            try {
                doc.save(out, format);
            } catch (IOException e) {
                assertTrue(e.getMessage().contains("levels deep"), e.getMessage());
                assertEquals(0, out.size());
                continue;
            }
            PassDocument again = PassDocument.load(new ByteArrayInputStream(out.toByteArray()), format, "http://x/m");
            assertEquals(doc.contentHash(), again.contentHash(), format.name());
        }
    }

    @Test
    void manyInvalidIrisAndPrefixesDoNotSlowDownLoading() throws Exception {
        StringBuilder json = new StringBuilder("{\"@graph\":[");
        for (int i = 0; i < 40_000; i++) json.append(i == 0 ? "" : ",").append("\n{\"@id\":\"http://x/a ").append(i).append("\",\"http://x/p\":1}");
        PassDocument doc = load(json + "]}", RdfFormat.JSON_LD, LoadOptions.defaults());
        assertEquals(40_000, doc.loadIssues().size());
        assertEquals(40_001, doc.loadIssues().get(39_999).line());

        StringBuilder xml = new StringBuilder("<r0:RDF");
        for (int i = 0; i < 5_000; i++) xml.append(" xmlns:r").append(i).append("=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\"");
        assertThrows(IOException.class, () -> load(xml + ">" + " r1:about=\"a b\"".repeat(50_000), RdfFormat.RDF_XML, LoadOptions.defaults()));
    }

    @Test
    void externalContextsAreOnlyLoadedWhenAllowed() throws Exception {
        AtomicInteger requests = new AtomicInteger();
        HttpServer server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            requests.incrementAndGet();
            byte[] context = "{\"@context\":{\"p\":\"http://x/p\"}}".getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/ld+json");
            exchange.sendResponseHeaders(200, context.length);
            exchange.getResponseBody().write(context);
            exchange.close();
        });
        server.start();
        try {
            String address = "http://127.0.0.1:" + server.getAddress().getPort();
            String json = "{\"@context\":\"" + address + "/c\",\"@id\":\"http://x/a\",\"p\":\"v\"}";
            refused("external context", json, RdfFormat.JSON_LD);
            assertEquals(0, requests.get());
            PassDocument doc = load(json, RdfFormat.JSON_LD, LoadOptions.defaults().allowRemoteContexts());
            assertEquals(1, requests.get());
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            doc.save(out, RdfFormat.N_TRIPLES);
            assertTrue(out.toString(StandardCharsets.UTF_8).contains("<http://x/p> \"v\""));

            // the same for a document on a server
            server.createContext("/model", exchange -> {
                byte[] model = json.getBytes(StandardCharsets.UTF_8);
                exchange.getResponseHeaders().add("Content-Type", "application/ld+json");
                exchange.sendResponseHeaders(200, model.length);
                exchange.getResponseBody().write(model);
                exchange.close();
            });
            ModelLocation location = ModelLocation.of(address + "/model");
            IOException e = assertThrows(IOException.class, () -> PassDocument.open(location));
            assertTrue(e.getMessage().contains("external context"), e.getMessage());
            assertEquals(1, requests.get());
            PassDocument opened = PassDocument.open(location, LoadOptions.defaults().allowRemoteContexts());
            assertEquals(doc.contentHash(), opened.contentHash());
        } finally {
            server.stop(0);
        }
    }
}
