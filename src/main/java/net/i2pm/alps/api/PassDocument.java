package net.i2pm.alps.api;

import net.i2pm.alps.core.GraphDocument;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * A loaded or newly created PASS document: one RDF graph holding one or more process models.
 * <p>
 * The document is the single source of truth. Element objects are live views on it: changes made through
 * any view are immediately visible through all others, and {@link #save} writes exactly what the document
 * holds, including statements this library does not interpret.
 * <p>
 * Not thread-safe: use one document per thread or synchronize externally.
 */
public interface PassDocument {

    /** Loads a document from a file; the format is taken from the file extension (see {@link RdfFormat#fromFileName}). */
    static PassDocument load(Path file) throws IOException {
        return GraphDocument.load(file);
    }

    /** Loads a document from a stream. {@code baseIri} resolves relative IRIs in the data. */
    static PassDocument load(InputStream in, RdfFormat format, String baseIri) throws IOException {
        return GraphDocument.load(in, format, baseIri);
    }

    /** Creates an empty document whose new elements get IRIs under {@code baseIri}. */
    static PassDocument create(String baseIri) {
        return GraphDocument.create(baseIri);
    }

    /** The IRI new elements are created under. */
    String baseIri();

    /** All process models in the document. */
    List<PassProcessModel> processModels();

    /** All PASS elements of the given kind, e.g. {@code elements(Subject.class)}. */
    <T extends PassElement> List<T> elements(Class<T> kind);

    /** The element with the given IRI, if the document knows it as a PASS element. */
    Optional<PassElement> element(String iri);

    /** The first element whose {@code hasModelComponentID} equals {@code id}. */
    Optional<PassElement> elementById(String id);

    /** Adds a new, empty process model. */
    PassProcessModel createProcessModel(String id);

    /** Saves to a file; the format is taken from the file extension. */
    void save(Path file) throws IOException;

    /** Writes the document to a stream in the given format. */
    void save(OutputStream out, RdfFormat format) throws IOException;
}
