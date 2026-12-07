package net.i2pm.alps.api;

import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Any element of a PASS model (a {@code standard-pass-ont:PASSProcessModelElement}).
 * <p>
 * Elements are views on their {@link PassDocument}; two views of the same IRI in the same document are equal.
 */
public interface PassElement {

    /** The element's IRI. */
    String iri();

    /** The document this element lives in. */
    PassDocument document();

    /** The {@code hasModelComponentID} value. */
    Optional<String> id();

    void setId(String id);

    /** The label to show: English if present, else untagged, else any. */
    Optional<String> label();

    /** All labels by language tag ({@code ""} for untagged). */
    Map<String, String> labels();

    /** Sets the label for one language ({@code ""} for untagged), replacing any previous label in that language. */
    void setLabel(String text, String language);

    /** The IRIs of the types stated for this element in the document (not inferred ones). */
    Set<String> typeIris();

    /** Whether the element has this type, directly or through the ontologies' class hierarchy. */
    boolean hasType(String typeIri);

    /** This element as a more specific kind, if it is one. */
    <T extends PassElement> Optional<T> as(Class<T> kind);
}
