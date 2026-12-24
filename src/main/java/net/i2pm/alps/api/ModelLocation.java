package net.i2pm.alps.api;

import net.i2pm.alps.core.FileLocation;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Path;

/**
 * Where a model is stored: the place {@link PassDocument#open(ModelLocation)} reads it from and
 * {@link PassDocument#save()} writes it back to. A program that uses locations does not depend on the kind of storage;
 * {@link #of(String)} chooses it from a text, for example from a configuration file.
 * <p>
 * The library brings files and models on a server ({@link HttpLocation}). Other storages, such as a database, are added
 * by implementing this interface: methods that read and write a whole model as bytes, with a revision that tells whether it has changed.
 */
public interface ModelLocation {

    /**
     * A stored model as read.
     *
     * @param content  the model's bytes
     * @param format   their format
     * @param baseIri  resolves relative IRIs in the content
     * @param revision identifies this stored state: a different state has a different revision; never null or empty
     */
    record Stored(byte[] content, RdfFormat format, String baseIri, String revision) {
    }

    /**
     * The location a text names: a file path, a {@code file:} URI, or the {@code http:} or {@code https:} address of a
     * model on a server (see {@link HttpLocation}, also for servers that want a login).
     *
     * @throws IllegalArgumentException if an address is not valid, or contains a user name or password
     */
    static ModelLocation of(String location) {
        String lower = location.toLowerCase(java.util.Locale.ROOT);
        if (lower.startsWith("http:") || lower.startsWith("https:")) {   // also mistyped ones: they are no file names
            return HttpLocation.at(location);
        }
        return file(lower.startsWith("file:") ? Path.of(URI.create(location)) : Path.of(location));
    }

    /**
     * A file. It is written in the format of its extension, where {@code .ttl} means
     * {@link RdfFormat#CANONICAL_TURTLE}, the form made for git.
     */
    static ModelLocation file(Path path) {
        return new FileLocation(path, null);
    }

    /** A file in the given format, whatever its extension: it is read and written in this format. */
    static ModelLocation file(Path path, RdfFormat format) {
        return new FileLocation(path, java.util.Objects.requireNonNull(format, "format"));
    }

    /** A name for messages, such as the file's path. */
    String name();

    /** The format {@link #write} gets the model in. */
    RdfFormat format() throws IOException;

    /**
     * Reads the stored model.
     *
     * @throws java.nio.file.NoSuchFileException if there is none
     */
    Stored read() throws IOException;

    /**
     * Stores a model, replacing the stored one, and returns the new revision (never null or empty).
     *
     * @param content          the model in {@link #format()}
     * @param expectedRevision the revision the stored model must still have; null to store in any case
     * @throws ConcurrentChangeException if the stored model has another revision or no longer exists; nothing is written
     */
    String write(byte[] content, String expectedRevision) throws IOException;
}
