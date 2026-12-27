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
 * any view are immediately visible through all others, and {@link #save} writes everything the document holds,
 * including statements this library does not interpret. By default it also writes the reverse direction of
 * links (see {@link SaveOptions}); {@link SaveOptions#linksAsStated()} writes exactly what the document holds.
 * <p>
 * Not thread-safe: use one document per thread or synchronize externally.
 */
public interface PassDocument {

    /**
     * Loads a document from a file with {@link LoadOptions#defaults()}: invalid IRIs are repaired and reported in
     * {@link #loadIssues()}. The format is taken from the file extension (see {@link RdfFormat#fromFileName}).
     */
    static PassDocument load(Path file) throws IOException {
        return GraphDocument.load(file, LoadOptions.defaults());
    }

    /** Loads a document from a file with the given options. */
    static PassDocument load(Path file, LoadOptions options) throws IOException {
        return GraphDocument.load(file, options);
    }

    /** Loads a document from a stream with {@link LoadOptions#defaults()}. {@code baseIri} resolves relative IRIs. */
    static PassDocument load(InputStream in, RdfFormat format, String baseIri) throws IOException {
        return GraphDocument.load(in, format, baseIri, LoadOptions.defaults());
    }

    /** Loads a document from a stream with the given options. {@code baseIri} resolves relative IRIs. */
    static PassDocument load(InputStream in, RdfFormat format, String baseIri, LoadOptions options) throws IOException {
        return GraphDocument.load(in, format, baseIri, options);
    }

    /**
     * Opens the model stored at a location, given as text: a file path or an {@code https:} address (see
     * {@link ModelLocation#of}). {@link #save()} writes it back there.
     */
    static PassDocument open(String location) throws IOException {
        return open(ModelLocation.of(location), LoadOptions.defaults());
    }

    /** Opens the model in a file; {@link #save()} writes it back there. */
    static PassDocument open(Path file) throws IOException {
        return open(ModelLocation.file(file), LoadOptions.defaults());
    }

    /** Opens the model stored at a location; {@link #save()} writes it back there. */
    static PassDocument open(ModelLocation location) throws IOException {
        return open(location, LoadOptions.defaults());
    }

    /** Opens the model stored at a location with the given options; {@link #save()} writes it back there. */
    static PassDocument open(ModelLocation location, LoadOptions options) throws IOException {
        return GraphDocument.open(location, options);
    }

    /** Creates an empty document whose new elements get IRIs under {@code baseIri}. */
    static PassDocument create(String baseIri) {
        return GraphDocument.create(baseIri);
    }

    /** The IRI new elements are created under. */
    String baseIri();

    /** What the library had to work around while loading (empty for created documents and clean files). */
    List<LoadIssue> loadIssues();

    /** All process models in the document. */
    List<PassProcessModel> processModels();

    /** All PASS elements of the given kind, e.g. {@code elements(Subject.class)}, sorted by IRI. */
    <T extends PassElement> List<T> elements(Class<T> kind);

    /** The element with the given IRI, if the document knows it as a PASS element. */
    Optional<PassElement> element(String iri);

    /**
     * The element whose {@code hasModelComponentID} equals {@code id}; if several have it, the one with the smallest
     * IRI.
     */
    Optional<PassElement> elementById(String id);

    /**
     * The element of the given kind whose {@code hasModelComponentID} equals {@code id}, for example
     * {@code elementById("Customer", Subject.class)}; if several have it, the one with the smallest IRI. Empty if no
     * element of that kind has the ID.
     */
    <T extends PassElement> Optional<T> elementById(String id, Class<T> kind);

    /**
     * The label of any resource the document describes, also of what is not a PASS element, such as a class the
     * model defines (element categories): its {@code rdfs:label}, else its {@code hasModelComponentLabel}.
     */
    Optional<String> labelOf(String iri);

    /** Adds a new, empty process model. */
    PassProcessModel createProcessModel(String id);

    /**
     * Checks the document's process models for modelling mistakes and incomplete parts, with this document's
     * {@link #validationOptions()}. Never changes the model.
     */
    ValidationReport validate();

    /**
     * Checks the document with the given options (see {@link ValidationOptions}). Never changes the model. As long as
     * the document does not change, validating again with the same checks returns the same report without
     * checking again.
     */
    ValidationReport validate(ValidationOptions options);

    /**
     * A number that grows with every change of the document's statements, made through the API or directly in the
     * raw model; equal numbers mean an unchanged document.
     */
    long revision();

    /**
     * The report of the last validation, if the document has not changed since; empty if it was never validated or
     * has changed. Lets a later step (such as SiSi's model check) skip validating again.
     */
    Optional<ValidationReport> currentValidation();

    /** The options used by {@link #validate()} and on saving; set by {@link LoadOptions#validation} on loading. */
    ValidationOptions validationOptions();

    /** Changes the options used by {@link #validate()} and on saving. */
    void setValidationOptions(ValidationOptions options);

    /**
     * Where the document was opened or last saved with {@link #saveAs}; empty for documents that were created or
     * loaded with {@code load}.
     */
    Optional<ModelLocation> location();

    /**
     * Whether the document has changes that are not stored at its {@link #location()}. True for a document without a
     * location.
     */
    boolean hasUnsavedChanges();

    /**
     * Saves the document back to its {@link #location()}. Does nothing without {@link #hasUnsavedChanges() changes}.
     * Validates first if the {@link #validationOptions()} say so.
     *
     * @throws ConcurrentChangeException if someone else changed the stored model since the document was opened or last
     *                                   saved; nothing is written then, and {@link #mergeWithStored()} helps
     * @throws IllegalStateException     if the document has no location; use {@link #saveAs}
     */
    void save() throws IOException;

    /**
     * Saves the document to a location, replacing what is stored there, and makes it the document's
     * {@link #location()}. With the document's own location it overwrites the changes of others.
     */
    void saveAs(ModelLocation location) throws IOException;

    /**
     * Merges this document with the model stored at its {@link #location()} now, after {@link #save()} failed with a
     * {@link ConcurrentChangeException}: {@code base} is the state that was opened or last saved, {@code ours} this
     * document, {@code theirs} the stored one (see {@link PassMerge}). This document is not changed. The merged
     * document has the same location: look at the conflicts, then {@link #save()} it.
     *
     * @throws IllegalStateException    if the document has no location
     * @throws IllegalArgumentException if one of the documents cannot be merged (see {@link PassMerge#threeWay})
     */
    PassMerge.Result mergeWithStored() throws IOException;

    /**
     * Saves to a file with {@link SaveOptions#defaults()}; the format is taken from the file extension.
     * If the {@link #validationOptions()} say so, the document is validated first (see {@link ValidationOptions}).
     */
    default void save(Path file) throws IOException {
        save(file, SaveOptions.defaults());
    }

    /** Saves to a file; the format is taken from the file extension. */
    void save(Path file, SaveOptions options) throws IOException;

    /** Saves to a file in the given format, for example {@link RdfFormat#CANONICAL_TURTLE}, with {@link SaveOptions#defaults()}. */
    default void save(Path file, RdfFormat format) throws IOException {
        save(file, format, SaveOptions.defaults());
    }

    /** Saves to a file in the given format. */
    void save(Path file, RdfFormat format, SaveOptions options) throws IOException;

    /**
     * The content hash: the lowercase hexadecimal SHA-256 of the document in {@link RdfFormat#CANONICAL_TURTLE} with
     * {@link SaveOptions#defaults()}. Equal documents have equal hashes, in every PASS library, whatever file format
     * and statement order they were loaded from; any change of a statement changes it.
     *
     * @throws IllegalArgumentException if the document's blank nodes do not form trees (see {@link RdfFormat#CANONICAL_TURTLE})
     */
    String contentHash();

    /** Writes the document to a stream in the given format, with {@link SaveOptions#defaults()}. */
    default void save(OutputStream out, RdfFormat format) throws IOException {
        save(out, format, SaveOptions.defaults());
    }

    /** Writes the document to a stream in the given format. */
    void save(OutputStream out, RdfFormat format, SaveOptions options) throws IOException;
}
