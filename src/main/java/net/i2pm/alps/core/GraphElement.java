package net.i2pm.alps.core;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.datatypes.TypeMapper;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.vocabulary.RDF;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Base class of all element views: a {@link PassElement} backed by one resource of a {@link GraphDocument}.
 * <p>
 * Used directly for elements whose type has no more specific registered view. Subclasses implement the
 * specific API interfaces with the protected helpers below; extensions can do the same.
 */
class GraphElement implements PassElement {

    /** Properties that lead from a container to the elements inside it. */
    static final List<Property> CONTAINMENT = List.of(
            StandardPass.contains, StandardPass.containsBehavior, StandardPass.containsBaseBehavior);

    /** The white space around a number: what JavaScript's trim removes (the same in all PASS libraries). */
    private static final String SPACE =
            "[\\t\\n\\x0B\\f\\r \\u00A0\\u1680\\u2000-\\u200A\\u2028\\u2029\\u202F\\u205F\\u3000\\uFEFF]*+";
    private static final Pattern INTEGER = Pattern.compile(SPACE + "([+-]?[0-9]++)" + SPACE);
    private static final Pattern UNLIMITED = Pattern.compile(SPACE + "\\*" + SPACE);

    protected final GraphDocument document;
    protected final Resource resource;

    GraphElement(GraphDocument document, Resource resource) {
        this.document = document;
        this.resource = resource.inModel(document.model());
    }

    /** The underlying Jena resource, attached to the document's inference model. */
    public Resource resource() {
        return resource;
    }

    // ---------------------------------------------------------------- PassElement

    @Override
    public String iri() {
        return resource.isURIResource() ? resource.getURI() : "_:" + resource.getId().getLabelString();
    }

    @Override
    public PassDocument document() {
        return document;
    }

    @Override
    public Optional<String> id() {
        return string(StandardPass.hasModelComponentID);
    }

    @Override
    public void setId(String id) {
        setString(StandardPass.hasModelComponentID, id);
    }

    @Override
    public Optional<String> label() {
        return chooseLabel(labels());
    }

    /**
     * The label to show from labels sorted by language tag: the first English one ({@code en} or {@code en-*}), else
     * the untagged one, else the first. The same rule in every PASS library, independent of statement order.
     */
    private static Optional<String> chooseLabel(Map<String, String> labelsByTag) {
        for (var e : labelsByTag.entrySet()) {
            if (e.getKey().equals("en") || e.getKey().startsWith("en-")) return Optional.of(e.getValue());
        }
        if (labelsByTag.containsKey("")) return Optional.of(labelsByTag.get(""));
        return labelsByTag.values().stream().findFirst();
    }

    /**
     * The labels by language tag, sorted by tag; of several labels with the same tag the smallest text (strings
     * compare by UTF-16 code units), so the result never depends on statement order.
     */
    @Override
    public Map<String, String> labels() {
        Map<String, String> labels = new TreeMap<>();
        for (RDFNode n : resource.listProperties(StandardPass.hasModelComponentLabel).mapWith(Statement::getObject).toList()) {
            if (n.isLiteral()) {
                labels.merge(n.asLiteral().getLanguage(), n.asLiteral().getLexicalForm(),
                        (a, b) -> a.compareTo(b) <= 0 ? a : b);
            }
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(labels));
    }

    @Override
    public void setLabel(String text, String language) {
        String lang = language == null ? "" : language;
        List<Statement> old = new ArrayList<>();
        for (Statement s : rawStatements(StandardPass.hasModelComponentLabel)) {
            if (s.getObject().isLiteral() && s.getObject().asLiteral().getLanguage().equalsIgnoreCase(lang)) old.add(s);
        }
        document.remove(old);
        if (text != null) resource.addProperty(StandardPass.hasModelComponentLabel, text, lang);
    }

    @Override
    public Optional<String> comment() {
        return string(StandardPass.hasModelComponentComment);
    }

    @Override
    public void setComment(String comment) {
        setString(StandardPass.hasModelComponentComment, comment);
    }

    @Override
    public Map<String, List<String>> literals() {
        Map<String, List<String>> result = new java.util.TreeMap<>();
        for (Statement s : document.rawModel().listStatements(resource.inModel(document.rawModel()), null,
                (RDFNode) null).toList()) {
            if (s.getObject().isLiteral()) {
                result.computeIfAbsent(s.getPredicate().getURI(), k -> new ArrayList<>())
                        .add(s.getObject().asLiteral().getLexicalForm());
            }
        }
        result.replaceAll((k, v) -> v.stream().sorted().toList());
        return Collections.unmodifiableMap(result);
    }

    @Override
    public Set<String> typeIris() {
        Set<String> types = new LinkedHashSet<>();
        for (RDFNode t : document.rawModel().listObjectsOfProperty(resource.inModel(document.rawModel()), RDF.type).toList()) {
            if (t.isURIResource()) types.add(t.asResource().getURI());
        }
        return Collections.unmodifiableSet(types);
    }

    @Override
    public boolean hasType(String typeIri) {
        return is(document.model().getResource(typeIri));
    }

    @Override
    public <T extends PassElement> Optional<T> as(Class<T> kind) {
        GraphElement view = document.view(resource);
        return kind.isInstance(view) ? Optional.of(kind.cast(view)) : Optional.empty();
    }

    @Override
    public List<PassElement> containers() {
        return List.copyOf(containerElements());
    }

    @Override
    public List<String> values(String propertyIri) {
        List<String> result = new ArrayList<>();
        for (Statement s : resource.listProperties(property(propertyIri)).toList()) {
            if (s.getObject().isLiteral()) result.add(s.getObject().asLiteral().getLexicalForm());
        }
        Collections.sort(result);
        return List.copyOf(result);
    }

    @Override
    public Optional<String> value(String propertyIri) {
        return values(propertyIri).stream().findFirst();
    }

    @Override
    public void setValue(String propertyIri, String value) {
        setString(property(propertyIri), value);
    }

    @Override
    public void setValue(String propertyIri, String lexicalForm, String datatypeIri) {
        Property p = property(propertyIri);
        removeAll(p);
        if (lexicalForm != null) {
            resource.addLiteral(p, document.model().createTypedLiteral(lexicalForm,
                    TypeMapper.getInstance().getSafeTypeByName(datatypeIri)));
        }
    }

    @Override
    public List<PassElement> related(String propertyIri) {
        return objects(property(propertyIri), PassElement.class);
    }

    @Override
    public void addRelated(String propertyIri, PassElement target) {
        link(property(propertyIri), element(target));
    }

    @Override
    public void removeRelated(String propertyIri, PassElement target) {
        unlink(property(propertyIri), element(target));
    }

    @Override
    public void addType(String typeIri) {
        addType(document.model().createResource(typeIri));
    }

    @Override
    public void removeType(String typeIri) {
        removeType(document.model().createResource(typeIri));
    }

    @Override
    public void delete() {
        document.delete(this);
    }

    // ---------------------------------------------------------------- reading helpers for views

    /** Whether the element has a type, directly or by inference. */
    protected boolean is(Resource type) {
        return document.hasType(resource, type);
    }

    /** Views of the objects of {@code property} that are of the given kind, sorted by IRI, without duplicates. */
    protected <T extends PassElement> List<T> objects(Property property, Class<T> kind) {
        Set<T> result = new LinkedHashSet<>();
        for (RDFNode n : resource.listProperties(property).mapWith(Statement::getObject).toList()) {
            if (n.isResource()) {
                GraphElement view = document.view(n.asResource());
                if (kind.isInstance(view)) result.add(kind.cast(view));
            }
        }
        return sortedByIri(result);
    }

    /** The first object of {@code property} of the given kind. */
    protected <T extends PassElement> Optional<T> object(Property property, Class<T> kind) {
        return objects(property, kind).stream().findFirst();
    }

    /** Views of the elements of the given kind that point to this element with {@code property}. */
    protected <T extends PassElement> List<T> subjectsWith(Property property, Class<T> kind) {
        Set<T> result = new LinkedHashSet<>();
        for (Resource r : document.model().listSubjectsWithProperty(property, resource).toList()) {
            GraphElement view = document.view(r);
            if (kind.isInstance(view)) result.add(kind.cast(view));
        }
        return sortedByIri(result);
    }

    /** Combines several lists of views into one without duplicates, sorted by IRI. */
    @SafeVarargs
    protected static <T extends PassElement> List<T> union(List<? extends T>... lists) {
        Set<T> result = new LinkedHashSet<>();
        for (List<? extends T> l : lists) result.addAll(l);
        return sortedByIri(result);
    }

    /**
     * The views sorted by IRI (by UTF-16 code units, as {@link String#compareTo}): the order of every list of elements,
     * the same in all PASS libraries and independent of how the statements were stored.
     */
    protected static <T extends PassElement> List<T> sortedByIri(java.util.Collection<T> elements) {
        List<T> result = new ArrayList<>(elements);
        result.sort(java.util.Comparator.comparing(PassElement::iri));
        return List.copyOf(result);
    }

    /**
     * The literal value of {@code property}; of several the smallest text (strings compare by UTF-16 code units), so the
     * result never depends on statement order. Objects that are not literals do not count.
     */
    protected Optional<String> string(Property property) {
        return values(property.getURI()).stream().findFirst();
    }

    /**
     * The value of {@link #string} as a number, whatever its datatype: an optional sign and the digits 0-9, with white
     * space around them, in the range of an {@code int}. Anything else (also {@code 1.0}) is no number.
     */
    protected OptionalInt integer(Property property) {
        Matcher m = INTEGER.matcher(string(property).orElse(""));
        if (!m.matches()) return OptionalInt.empty();
        try {
            return OptionalInt.of(Integer.parseInt(m.group(1)));
        } catch (NumberFormatException outOfRange) {
            return OptionalInt.empty();
        }
    }

    /** Whether the value of {@link #string} is {@code *}, with white space around it as for {@link #integer}. */
    boolean isUnlimited(Property property) {
        return UNLIMITED.matcher(string(property).orElse("")).matches();
    }

    /** The elements that contain this one directly, in either direction of containment. */
    protected List<GraphElement> containerElements() {
        List<GraphElement> result = new ArrayList<>();
        for (Property p : CONTAINMENT) result.addAll(subjectsWith(p, GraphElement.class));
        result.addAll(objects(StandardPass.belongsTo, GraphElement.class));
        return union(result);
    }

    /** The elements this one contains directly, in either direction of containment. */
    protected List<GraphElement> partElements() {
        List<GraphElement> result = new ArrayList<>();
        for (Property p : CONTAINMENT) result.addAll(objects(p, GraphElement.class));
        result.addAll(subjectsWith(StandardPass.belongsTo, GraphElement.class));
        return union(result);
    }

    /** All elements that contain this one, directly or indirectly, nearest first. */
    protected List<GraphElement> ancestors() {
        Set<GraphElement> seen = new LinkedHashSet<>();
        Deque<GraphElement> todo = new ArrayDeque<>(containerElements());
        while (!todo.isEmpty()) {
            GraphElement e = todo.poll();
            if (e.equals(this) || !seen.add(e)) continue;
            todo.addAll(e.containerElements());
        }
        return List.copyOf(seen);
    }

    /** The nearest element of a kind that contains this one, directly or indirectly. */
    protected <T extends PassElement> Optional<T> enclosing(Class<T> kind) {
        return ancestors().stream().filter(kind::isInstance).map(kind::cast).findFirst();
    }

    // ---------------------------------------------------------------- writing helpers for views

    /** Replaces all values of {@code property} with one string; {@code null} only removes them. */
    protected void setString(Property property, String value) {
        removeAll(property);
        if (value != null) resource.addProperty(property, value);
    }

    /** Replaces all values of {@code property} with one integer literal of the given XSD type. */
    protected void setInteger(Property property, long value, String xsdType) {
        removeAll(property);
        resource.addLiteral(property, document.model().createTypedLiteral(Long.toString(value),
                TypeMapper.getInstance().getSafeTypeByName(xsdType)));
    }

    /** Adds a statement linking this element to another one. */
    protected void link(Property property, GraphElement target) {
        resource.addProperty(property, target.resource);
    }

    /** Replaces all links of {@code property} with one to {@code target}; {@code null} only removes them. */
    protected void setLink(Property property, PassElement target) {
        removeAll(property);
        if (target != null) link(property, element(target));
    }

    /** Removes all values of {@code property} of this element, however they are stated (see {@link GraphDocument#remove}). */
    protected void removeAll(Property property) {
        document.remove(document.model().listStatements(resource, property, (RDFNode) null).toList());
    }

    /** Removes the link {@code this property target}, however it is stated. */
    protected void unlink(Property property, GraphElement target) {
        document.remove(document.model().listStatements(resource, property, target.resource).toList());
    }

    /** Removes all links {@code ? property this}, however they are stated. */
    protected void removeIncoming(Property property) {
        document.remove(document.model().listStatements(null, property, resource).toList());
    }

    /** Adds a type and refreshes the cached view. */
    protected void addType(Resource type) {
        resource.addProperty(RDF.type, type);
        document.invalidate(resource);
    }

    /** Removes a stated type and refreshes the cached view. */
    protected void removeType(Resource type) {
        document.remove(document.rawModel().listStatements(resource, RDF.type, type).toList());
        document.invalidate(resource);
    }

    /** Elements that must be deleted together with this one, beyond the parts it contains. */
    protected List<GraphElement> dependents() {
        return List.of();
    }

    /** Checks that another element belongs to the same document and returns its view. */
    protected GraphElement element(PassElement other) {
        if (!(other instanceof GraphElement g) || g.document != document) {
            throw new IllegalArgumentException(other + " belongs to another document");
        }
        return g;
    }

    private List<Statement> rawStatements(Property property) {
        return document.rawModel().listStatements(resource, property, (RDFNode) null).toList();
    }

    private Property property(String iri) {
        return document.model().createProperty(iri);
    }

    // ---------------------------------------------------------------- identity

    @Override
    public boolean equals(Object o) {
        return o instanceof GraphElement other && other.document == document && other.resource.equals(resource);
    }

    @Override
    public int hashCode() {
        return resource.hashCode();
    }

    @Override
    public String toString() {
        String kind = getClass().getSimpleName().replace("View", "");
        return kind + "[" + id().orElse(iri()) + "]";
    }
}
