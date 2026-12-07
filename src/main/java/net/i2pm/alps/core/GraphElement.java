package net.i2pm.alps.core;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.vocab.StandardPass;
import org.apache.jena.datatypes.DatatypeFormatException;
import org.apache.jena.rdf.model.Literal;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.vocabulary.RDF;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.Set;

/**
 * Base class of all element views: a {@link PassElement} backed by one resource of a {@link GraphDocument}.
 * <p>
 * Used directly for elements whose type has no more specific registered view. Subclasses implement the
 * specific API interfaces with the protected helpers below; extensions can do the same.
 */
public class GraphElement implements PassElement {

    protected final GraphDocument document;
    protected final Resource resource;

    public GraphElement(GraphDocument document, Resource resource) {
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
        Map<String, String> labels = labels();
        for (var e : labels.entrySet()) {
            if (e.getKey().equals("en") || e.getKey().startsWith("en-")) return Optional.of(e.getValue());
        }
        if (labels.containsKey("")) return Optional.of(labels.get(""));
        return labels.values().stream().findFirst();
    }

    @Override
    public Map<String, String> labels() {
        Map<String, String> labels = new LinkedHashMap<>();
        for (RDFNode n : resource.listProperties(StandardPass.hasModelComponentLabel).mapWith(Statement::getObject).toList()) {
            if (n.isLiteral()) labels.putIfAbsent(n.asLiteral().getLanguage(), n.asLiteral().getLexicalForm());
        }
        return Collections.unmodifiableMap(labels);
    }

    @Override
    public void setLabel(String text, String language) {
        String lang = language == null ? "" : language;
        for (Statement s : resource.listProperties(StandardPass.hasModelComponentLabel).toList()) {
            if (s.getObject().isLiteral() && s.getObject().asLiteral().getLanguage().equalsIgnoreCase(lang)) {
                document.model().remove(s);
            }
        }
        resource.addProperty(StandardPass.hasModelComponentLabel, text, lang);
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

    // ---------------------------------------------------------------- helpers for views

    /** Whether the element has a type, directly or by inference. */
    protected boolean is(Resource type) {
        return document.hasType(resource, type);
    }

    /** Views of the objects of {@code property} that are of the given kind, in a stable order without duplicates. */
    protected <T extends PassElement> List<T> objects(Property property, Class<T> kind) {
        Set<T> result = new LinkedHashSet<>();
        for (RDFNode n : resource.listProperties(property).mapWith(Statement::getObject).toList()) {
            if (n.isResource()) {
                GraphElement view = document.view(n.asResource());
                if (kind.isInstance(view)) result.add(kind.cast(view));
            }
        }
        return List.copyOf(result);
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
        return List.copyOf(result);
    }

    /** Combines several lists of views into one without duplicates, keeping the order. */
    @SafeVarargs
    protected static <T> List<T> union(List<? extends T>... lists) {
        Set<T> result = new LinkedHashSet<>();
        for (List<? extends T> l : lists) result.addAll(l);
        return List.copyOf(result);
    }

    protected Optional<String> string(Property property) {
        Statement s = resource.getProperty(property);
        return s != null && s.getObject().isLiteral() ? Optional.of(s.getObject().asLiteral().getLexicalForm()) : Optional.empty();
    }

    protected OptionalInt integer(Property property) {
        Statement s = resource.getProperty(property);
        if (s == null || !s.getObject().isLiteral()) return OptionalInt.empty();
        Literal l = s.getObject().asLiteral();
        try {
            return OptionalInt.of(l.getInt());
        } catch (DatatypeFormatException | NumberFormatException e) {
            try {
                return OptionalInt.of(Integer.parseInt(l.getLexicalForm().strip()));
            } catch (NumberFormatException e2) {
                return OptionalInt.empty();
            }
        }
    }

    /** Replaces all values of {@code property} with one string. */
    protected void setString(Property property, String value) {
        resource.removeAll(property);
        resource.addProperty(property, value);
    }

    /** Adds a statement linking this element to another one. */
    protected void link(Property property, GraphElement target) {
        resource.addProperty(property, target.resource);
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
