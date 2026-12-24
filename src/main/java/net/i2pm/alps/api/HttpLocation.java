package net.i2pm.alps.api;

import net.i2pm.alps.core.HttpModels;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import java.util.Objects;

/**
 * A model on a server, read with HTTP GET and written with HTTP PUT. This is
 * <ul>
 *   <li>a named graph of a triple store that speaks the SPARQL 1.1 Graph Store Protocol, such as Apache Jena Fuseki or
 *       Oxigraph: {@code https://server/dataset/data?graph=<the graph's IRI, percent-encoded>} (see
 *       {@link #graph}), or</li>
 *   <li>any address at which a server offers a model file; saving needs a server that accepts PUT there.</li>
 * </ul>
 * <b>Changes of others.</b> The revision is the model's {@linkplain PassDocument#contentHash() content hash}, so it does
 * not matter in which order or format the server sends the statements. Before writing, the location reads the stored
 * model again and compares. If the server sends an {@code ETag}, the write is bound to exactly that state with
 * {@code If-Match}; otherwise a change in the moment between checking and writing goes unnoticed. (Fuseki 6.4 and
 * Oxigraph 0.5 send none.) After writing, it reads the model back, because some triple stores rewrite values, such as
 * {@code "007"} to {@code "7"}: that does not count as a change by someone else.
 * <p>
 * <b>Credentials</b> are sent over HTTPS, and over plain HTTP only to this computer or after {@link #allowPlainHttp()}.
 * With credentials, redirects are not followed, so they never reach another address.
 * <p>
 * Immutable: the methods that change something return a new location.
 */
public final class HttpLocation implements ModelLocation {

    private final URI uri;
    private final Credentials credentials;
    private final RdfFormat format;
    private final boolean plainHttpAllowed;

    private HttpLocation(URI uri, Credentials credentials, RdfFormat format, boolean plainHttpAllowed) {
        this.uri = uri;
        this.credentials = credentials;
        this.format = format;
        this.plainHttpAllowed = plainHttpAllowed;
    }

    /**
     * The model at an {@code http:} or {@code https:} address.
     *
     * @throws IllegalArgumentException if it is not a valid address, or contains a user name or password (use
     *                                  {@link #credentials} instead)
     */
    public static HttpLocation at(String address) {
        URI uri;
        try {
            uri = URI.create(address);
        } catch (IllegalArgumentException e) {
            // Without the address: it may contain a password.
            throw new IllegalArgumentException("Not a valid http(s) address (are special characters percent-encoded?)");
        }
        String scheme = uri.getScheme() == null ? "" : uri.getScheme().toLowerCase(Locale.ROOT);
        String authority = uri.getRawAuthority();
        if (authority != null && authority.indexOf('@') >= 0) {
            throw new IllegalArgumentException("An address must not contain a user name or password; use credentials");
        }
        if (!(scheme.equals("http") || scheme.equals("https")) || uri.getHost() == null || uri.getRawFragment() != null) {
            throw new IllegalArgumentException("Not a valid http(s) address of a model"
                    + (address.indexOf('@') < 0 ? ": " + address : ""));   // with an @, it may contain a password
        }
        return new HttpLocation(uri, null, null, false);
    }

    /**
     * A named graph of a triple store.
     *
     * @param graphStore the address of the store's Graph Store Protocol service, for example
     *                   {@code https://server/dataset/data} (Fuseki) or {@code https://server/store} (Oxigraph)
     * @param graphIri   the graph's IRI; usually the model's
     */
    public static HttpLocation graph(String graphStore, String graphIri) {
        HttpLocation store = at(graphStore);
        return at(graphStore + (store.uri.getRawQuery() == null ? "?" : "&") + "graph="
                + URLEncoder.encode(graphIri, StandardCharsets.UTF_8).replace("+", "%20"));
    }

    /** This location with credentials. */
    public HttpLocation credentials(Credentials credentials) {
        return new HttpLocation(uri, Objects.requireNonNull(credentials, "credentials"), format, plainHttpAllowed);
    }

    /**
     * This location, writing the given format. Without it, an address that ends in a file name with a known extension
     * is written in that format; everything else, such as a graph, in {@link RdfFormat#CANONICAL_TURTLE}.
     */
    public HttpLocation format(RdfFormat format) {
        return new HttpLocation(uri, credentials, Objects.requireNonNull(format, "format"), plainHttpAllowed);
    }

    /** This location, sending credentials over plain HTTP too. Anyone on the way can then read them. */
    public HttpLocation allowPlainHttp() {
        return new HttpLocation(uri, credentials, format, true);
    }

    @Override
    public String name() {
        return uri.toString();
    }

    @Override
    public RdfFormat format() {
        return format != null ? format : HttpModels.formatOf(uri);
    }

    @Override
    public Stored read() throws IOException {
        return HttpModels.read(uri, authorization());
    }

    @Override
    public String write(byte[] content, String expectedRevision) throws IOException {
        return HttpModels.write(uri, authorization(), content, format(), expectedRevision);
    }

    private String authorization() throws IOException {
        if (credentials == null) return null;
        if (!uri.getScheme().equalsIgnoreCase("https") && !plainHttpAllowed && !HttpModels.isThisComputer(uri.getHost())) {
            throw new IOException("Credentials are not sent over plain HTTP to " + uri.getHost()
                    + ": use https, or allowPlainHttp()");
        }
        return credentials.authorization();
    }

    @Override
    public String toString() {
        return name();
    }
}
