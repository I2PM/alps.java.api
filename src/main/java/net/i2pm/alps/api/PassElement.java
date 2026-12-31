package net.i2pm.alps.api;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Any element of a PASS model (a {@code standard-pass-ont:PASSProcessModelElement}).
 * <p>
 * Elements are views on their {@link PassDocument}; two views of the same IRI in the same document are equal.
 * Besides the typed methods of the specific interfaces, every element offers generic access to any property by
 * IRI ({@link #values}, {@link #setValue}, {@link #related}), so properties without a typed method (for example
 * SimpleSim or 2D layout values) are still readable and writable.
 * <p>
 * Every list of elements (states, transitions, subjects, {@link #related}, ...) is sorted by IRI, comparing UTF-16
 * code units, and has no duplicates: the same order every time and in every PASS library, whatever order the file
 * states them in. It is not the order of the process. Where one element is returned and the document states several
 * (such as two targets of a transition), it is the first in this order.
 */
public interface PassElement {

    /** The element's IRI. */
    String iri();

    /** The document this element lives in. */
    PassDocument document();

    /** The {@code hasModelComponentID} value. */
    Optional<String> id();

    void setId(String id);

    /**
     * The label to show: the English one if present (of several, the one with the first tag: {@code en} before
     * {@code en-GB}), else the untagged one, else the one with the first language tag.
     */
    Optional<String> label();

    /**
     * All labels by language tag ({@code ""} for untagged), sorted by tag; of several labels with the same tag, the
     * smallest text. Strings compare by UTF-16 code units, so the result never depends on statement order.
     */
    Map<String, String> labels();

    /** Sets the label for one language ({@code ""} for untagged), replacing any previous label in that language. */
    void setLabel(String text, String language);

    /** The {@code hasModelComponentComment} value. */
    Optional<String> comment();

    /** Replaces the comment; {@code null} removes it. */
    void setComment(String comment);

    /** The IRIs of the types stated for this element in the document (not inferred ones). */
    Set<String> typeIris();

    /** Whether the element has this type, directly or through the ontologies' class hierarchy. */
    boolean hasType(String typeIri);

    /** This element as a more specific kind, if it is one. */
    <T extends PassElement> Optional<T> as(Class<T> kind);

    /** The elements that contain this one directly ({@code contains}, {@code belongsTo}, {@code containsBehavior}). */
    List<PassElement> containers();

    // ---------------------------------------------------------------- generic property access

    /** The lexical forms of all literal values of a property, e.g. a SimpleSim duration, sorted. */
    List<String> values(String propertyIri);

    /**
     * All literal values the document states for this element, by property IRI (lexical forms; labels included
     * without their language). Useful to copy data the typed methods do not cover, such as SimpleSim values.
     */
    Map<String, List<String>> literals();

    /** The literal value of a property; of several the first of {@link #values}. */
    Optional<String> value(String propertyIri);

    /** Replaces all values of a property with one plain string; {@code null} removes the values. */
    void setValue(String propertyIri, String value);

    /**
     * Replaces all values of a property with one typed literal, e.g.
     * {@code setValue(alpsNs + "hasSimpleSimDurationMeanValue", "PT5M", "http://www.w3.org/2001/XMLSchema#dayTimeDuration")}.
     * {@code null} as value removes the values.
     */
    void setValue(String propertyIri, String lexicalForm, String datatypeIri);

    /** The elements this element points to with a property. */
    List<PassElement> related(String propertyIri);

    /**
     * Adds a link from this element to another one of the same document, for properties without a typed method,
     * e.g. {@code addRelated(StandardPass.contains, state)}. The reverse direction of a property with an inverse
     * is read automatically and needs no second call.
     */
    void addRelated(String propertyIri, PassElement target);

    /** Removes the link from this element to {@code target}, in whichever direction the document states it. */
    void removeRelated(String propertyIri, PassElement target);

    /**
     * Adds a type, e.g. a class the model file defines itself. The element's kind ({@link #as}) follows the new
     * type where it is more specific.
     */
    void addType(String typeIri);

    /** Removes a type the document states for this element; inferred types cannot be removed. */
    void removeType(String typeIri);

    // ---------------------------------------------------------------- deleting

    /**
     * Removes this element from the document, together with the parts that only exist for it, and every
     * statement that refers to any of them.
     * <p>
     * What goes with an element: the elements it contains that no surviving element contains (a subject takes
     * its behaviors, a behavior its states, transitions and conditions), and dependents that make no sense
     * without it: the transitions of a state, the condition of a transition, the message exchanges of a subject
     * or message, the payload descriptions of a message. Views of deleted elements must not be used afterwards.
     */
    void delete();
}
