package net.i2pm.alps.core;

import net.i2pm.alps.api.ConcurrentChangeException;
import net.i2pm.alps.api.LoadOptions;
import net.i2pm.alps.api.ModelLocation;
import net.i2pm.alps.api.RdfFormat;

import java.io.IOException;
import java.io.InterruptedIOException;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.NoSuchFileException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Locale;
import java.util.Optional;

/** Reads and writes models over HTTP, for {@link net.i2pm.alps.api.HttpLocation}. */
public final class HttpModels {

    private static final String ACCEPT = "text/turtle, application/n-triples;q=0.9, application/rdf+xml;q=0.8, "
            + "application/ld+json;q=0.7, */*;q=0.1";
    private static final Duration CONNECT_TIMEOUT = Duration.ofSeconds(20);
    private static final Duration TIMEOUT = Duration.ofSeconds(60);

    private HttpModels() {
    }

    /** One client each for following and refusing redirects, made when first needed. */
    private static final class Clients {
        static final HttpClient FOLLOWING = client(HttpClient.Redirect.NORMAL);
        static final HttpClient DIRECT = client(HttpClient.Redirect.NEVER);

        static HttpClient client(HttpClient.Redirect redirects) {
            // HTTP/1.1: over plain HTTP, version 2 starts with an upgrade that some servers answer wrongly to a PUT.
            return HttpClient.newBuilder().version(HttpClient.Version.HTTP_1_1).followRedirects(redirects)
                    .connectTimeout(CONNECT_TIMEOUT).build();
        }
    }

    private record Read(ModelLocation.Stored stored, String etag) {
    }

    public static ModelLocation.Stored read(URI uri, String authorization) throws IOException {
        return get(uri, authorization).stored();
    }

    public static String write(URI uri, String authorization, byte[] content, RdfFormat format, String expectedRevision)
            throws IOException {
        String written = revision(content, format, baseIri(uri));   // first: nothing may fail once the model is stored
        String etag = null;
        if (expectedRevision != null) {
            Read current;
            try {
                current = get(uri, authorization);
            } catch (NoSuchFileException deleted) {
                throw new ConcurrentChangeException(uri.toString());
            }
            if (!expectedRevision.equals(current.stored().revision())) throw new ConcurrentChangeException(uri.toString());
            etag = current.etag();
        }
        HttpRequest.Builder request = request(uri, authorization).header("Content-Type", mediaType(format))
                .PUT(HttpRequest.BodyPublishers.ofByteArray(content));
        if (etag != null) request.header("If-Match", etag);
        HttpResponse<byte[]> response = send(Clients.DIRECT, request.build());
        if (response.statusCode() == 412 && expectedRevision != null) throw new ConcurrentChangeException(uri.toString());
        if (response.statusCode() / 100 != 2) throw failure("save", uri, response);
        return revisionAfterWriting(uri, authorization, content, format, written);
    }

    /**
     * Triple stores may rewrite values: Oxigraph and Fuseki's database turn {@code "007"} into {@code "7"}, Oxigraph also
     * {@code "PT0H30M"} into {@code "PT30M"}. So the stored model is read back: if it differs from the written one in
     * nothing but such values, its revision counts. With any other difference someone else was faster; the revision of
     * the written model then makes the next save notice it.
     */
    private static String revisionAfterWriting(URI uri, String authorization, byte[] content, RdfFormat format, String written) {
        try {
            ModelLocation.Stored now = get(uri, authorization).stored();
            if (now.revision().equals(written)) return written;
            boolean onlyValues = GraphDocument.hashWithoutValues(now.content(), now.format(), now.baseIri())
                    .equals(GraphDocument.hashWithoutValues(content, format, baseIri(uri)));
            return onlyValues ? now.revision() : written;
        } catch (IOException | IllegalArgumentException e) {
            return written;   // the model is stored; that it cannot be read back must not look like a failed save
        }
    }

    private static Read get(URI uri, String authorization) throws IOException {
        HttpRequest request = request(uri, authorization).header("Accept", ACCEPT).header("Cache-Control", "no-cache")
                .GET().build();
        HttpResponse<byte[]> response = send(authorization == null ? Clients.FOLLOWING : Clients.DIRECT, request);
        if (response.statusCode() == 404 || response.statusCode() == 410) {
            throw new NoSuchFileException(uri.toString(), null, "there is no model at this address");
        }
        if (response.statusCode() != 200) throw failure("read", uri, response);
        byte[] content = response.body();
        RdfFormat format = formatOf(response.headers().firstValue("Content-Type").orElse(""), uri, content)
                .orElseThrow(() -> new IOException("The server did not send a model from " + uri + " (content type "
                        + response.headers().firstValue("Content-Type").orElse("missing") + ")"));
        // Only a strong ETag identifies the exact state (RFC 9110, If-Match).
        String etag = response.headers().firstValue("ETag").filter(e -> e.startsWith("\"")).orElse(null);
        String base = baseIri(uri);
        return new Read(new ModelLocation.Stored(content, format, base, revision(content, format, base)), etag);
    }

    /**
     * The content hash; the hash of the bytes for a model that has none (see {@code contentHash()}), and for one that
     * cannot be read with the default options: the caller's options may allow it, or else reading it reports why.
     */
    private static String revision(byte[] content, RdfFormat format, String baseIri) {
        try {
            return GraphDocument.loadQuietly(content, format, baseIri, LoadOptions.defaults()).contentHash();
        } catch (IllegalArgumentException | IOException noCanonicalForm) {
            return "bytes:" + CanonicalTurtle.sha256(content);
        }
    }

    private static HttpRequest.Builder request(URI uri, String authorization) throws IOException {
        HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(uri.toASCIIString())).timeout(TIMEOUT);
        if (authorization != null) {
            try {
                request.header("Authorization", authorization);
            } catch (IllegalArgumentException e) {
                // Without the cause: its message contains the credentials.
                throw new IOException("The credentials contain a character that cannot be sent, such as a line break");
            }
        }
        return request;
    }

    private static HttpResponse<byte[]> send(HttpClient client, HttpRequest request) throws IOException {
        try {
            return client.send(request, HttpResponse.BodyHandlers.ofByteArray());
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new InterruptedIOException("Interrupted while waiting for " + request.uri());
        } catch (IOException e) {
            throw new IOException("No answer from " + request.uri() + ": "
                    + (e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()), e);
        }
    }

    private static IOException failure(String what, URI uri, HttpResponse<byte[]> response) {
        int status = response.statusCode();
        String reason = switch (status) {
            case 401 -> "the server wants a login, or refused the credentials";
            case 403 -> "the server does not allow it";
            case 405, 501 -> "the server does not support it at this address";
            case 301, 302, 303, 307, 308 -> "the server points to another address: "
                    + response.headers().firstValue("Location").filter(l -> l.indexOf('@') < 0).orElse("(not shown)");
            default -> "the server answered with an error";
        };
        String detail = new String(response.body(), 0, Math.min(response.body().length, 300), StandardCharsets.UTF_8)
                .replaceAll("[\\s\\p{Cntrl}]+", " ").strip();
        boolean text = !detail.isEmpty() && !detail.startsWith("<");
        return new IOException("Could not " + what + " " + uri + ": " + reason + " (HTTP " + status + ")"
                + (text ? ": " + detail : ""));
    }

    // ---------------------------------------------------------------- formats and addresses

    /** The format to write at an address: that of its file name, else canonical Turtle. */
    public static RdfFormat formatOf(URI uri) {
        RdfFormat byName = byName(uri).orElse(RdfFormat.TURTLE);
        return byName == RdfFormat.TURTLE ? RdfFormat.CANONICAL_TURTLE : byName;
    }

    private static Optional<RdfFormat> byName(URI uri) {
        String path = uri.getPath() == null ? "" : uri.getPath();
        String name = path.substring(path.lastIndexOf('/') + 1);
        if (name.isEmpty() || graph(uri) != null) return Optional.empty();
        try {
            return RdfFormat.fromFileName(Path.of(name));
        } catch (java.nio.file.InvalidPathException e) {
            return Optional.empty();
        }
    }

    /** By content type; servers of plain files often send a general one, then by name and content as for a file. */
    private static Optional<RdfFormat> formatOf(String contentType, URI uri, byte[] content) {
        String type = contentType.split(";", 2)[0].strip().toLowerCase(Locale.ROOT);
        switch (type) {
            case "text/turtle", "application/x-turtle", "application/turtle":
                return Optional.of(RdfFormat.TURTLE);
            case "application/n-triples":
                return Optional.of(RdfFormat.N_TRIPLES);
            case "application/rdf+xml":
                return Optional.of(RdfFormat.RDF_XML);
            case "application/ld+json":
                return Optional.of(RdfFormat.JSON_LD);
            case "text/html", "application/xhtml+xml":
                return Optional.empty();   // a login or error page, not a model
            default:
                Optional<RdfFormat> byName = byName(uri);
                if (byName.isPresent() && (byName.get() == RdfFormat.TURTLE || byName.get() == RdfFormat.N_TRIPLES)) return byName;
                Optional<RdfFormat> byContent = FormatDetection.fromContent(content);
                return byContent.isPresent() ? byContent : byName;
        }
    }

    private static String mediaType(RdfFormat format) {
        return switch (format) {
            case RDF_XML -> "application/rdf+xml";
            case TURTLE, CANONICAL_TURTLE -> "text/turtle; charset=utf-8";
            case N_TRIPLES -> "application/n-triples";
            case JSON_LD -> "application/ld+json";
        };
    }

    /** The base IRI of a stored model: its graph's IRI, else its address. */
    private static String baseIri(URI uri) {
        String graph = graph(uri);
        if (graph != null && graph.matches("[A-Za-z][A-Za-z0-9+.-]*:[^\\s\\p{Cntrl}<>\"{}|\\\\^`]*")) return graph;
        String address = uri.toString();
        int query = address.indexOf('?');
        return query < 0 ? address : address.substring(0, query);
    }

    /** The graph a Graph Store Protocol address names, or null. */
    private static String graph(URI uri) {
        if (uri.getRawQuery() == null) return null;
        for (String part : uri.getRawQuery().split("&")) {
            if (part.startsWith("graph=")) return URLDecoder.decode(part.substring(6), StandardCharsets.UTF_8);
        }
        return null;
    }

    /** Whether a host is this computer, by its name or literal address; names are not looked up. */
    public static boolean isThisComputer(String host) {
        String h = host.toLowerCase(Locale.ROOT);
        return h.equals("localhost") || h.endsWith(".localhost") || h.equals("[::1]")
                || h.matches("127\\.\\d{1,3}\\.\\d{1,3}\\.\\d{1,3}");
    }
}
