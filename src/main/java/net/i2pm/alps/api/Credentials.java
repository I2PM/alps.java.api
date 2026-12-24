package net.i2pm.alps.api;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.Objects;

/**
 * How a program identifies itself to a server. The library asks for the credentials each time it opens or saves, so an own
 * implementation can fetch them from a key store, ask the user, or renew a token. They are never stored in a model or
 * shown in messages.
 */
@FunctionalInterface
public interface Credentials {

    /** The value of the {@code Authorization} header, or null for none. */
    String authorization() throws IOException;

    /** A user name and a password (HTTP basic authentication). */
    static Credentials basic(String user, String password) {
        if (user.indexOf(':') >= 0) throw new IllegalArgumentException("A user name cannot contain a colon");
        String value = "Basic " + Base64.getEncoder()
                .encodeToString((user + ":" + Objects.requireNonNull(password, "password")).getBytes(StandardCharsets.UTF_8));
        return () -> value;
    }

    /** A token, for example from a single sign-on (HTTP bearer authentication). */
    static Credentials bearer(String token) {
        String value = "Bearer " + Objects.requireNonNull(token, "token");
        return () -> value;
    }
}
