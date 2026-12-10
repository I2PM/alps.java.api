package net.i2pm.alps.core;

import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Node;
import org.apache.jena.graph.Triple;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.vocabulary.OWL2;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The inferences every document gets over the bundled ontologies: class and property hierarchies (as in RDFS,
 * without domain and range) and the inverse of every {@code owl:inverseOf} pair, so a link can be read from either
 * end however the file stated it. Hierarchy statements inside the document (a model file may define its own
 * subclasses) take part, too.
 * <p>
 * The inferences are materialized and kept up to date edit by edit, the same way in all PASS libraries. The
 * hierarchies are closed in advance, so every conclusion follows from a single statement of the document: adding a
 * statement adds its own conclusions ({@link #conclusions}), and removing one takes out those of its conclusions that
 * no remaining statement entails ({@link #supported}). Only hierarchy statements of the document change the rules
 * themselves; they recompute everything.
 */
final class Inference {

    private static final Node TYPE = RDF.type.asNode();
    private static final Node SUB_CLASS = RDFS.subClassOf.asNode();
    private static final Node SUB_PROPERTY = RDFS.subPropertyOf.asNode();
    private static final Node INVERSE = OWL2.inverseOf.asNode();

    private Inference() { }

    /** Whether a statement of this property changes the hierarchy itself. */
    static boolean isHierarchy(Node predicate) {
        return predicate.equals(SUB_CLASS) || predicate.equals(SUB_PROPERTY) || predicate.equals(INVERSE);
    }

    /** A way a statement of a property holds: with {@code property}, in the same or the opposite direction. */
    record Entailment(Node property, boolean inverse) { }

    /** Class and property hierarchies and inverses, closed transitively, for one set of hierarchy statements. */
    static final class Hierarchy {
        private static volatile Hierarchy schemaOnly;
        private static volatile List<Triple> schemaStatements;

        private final Map<Node, Set<Node>> superClasses;
        private final Map<Node, Set<Node>> superProperties;
        private final Map<Node, Set<Node>> inverses;
        private final Map<Node, List<Entailment>> entailedCache = new ConcurrentHashMap<>();
        private volatile Map<Node, List<Entailment>> entailers;

        private Hierarchy(Iterable<Triple> statements) {
            Map<Node, Set<Node>> subClass = new HashMap<>();
            Map<Node, Set<Node>> subProperty = new HashMap<>();
            Map<Node, Set<Node>> inv = new HashMap<>();
            for (Triple t : statements) {
                Node p = t.getPredicate();
                if (p.equals(SUB_CLASS)) add(subClass, t.getSubject(), t.getObject());
                else if (p.equals(SUB_PROPERTY)) add(subProperty, t.getSubject(), t.getObject());
                else if (p.equals(INVERSE)) {
                    add(inv, t.getSubject(), t.getObject());
                    add(inv, t.getObject(), t.getSubject());
                }
            }
            superClasses = closure(subClass);
            superProperties = closure(subProperty);
            inverses = inv;
        }

        /** The hierarchy of the ontologies plus the hierarchy statements of a document (if it has any). */
        static Hierarchy of(Graph raw) {
            List<Triple> own = new ArrayList<>();
            for (Node p : List.of(SUB_CLASS, SUB_PROPERTY, INVERSE)) {
                raw.find(Node.ANY, p, Node.ANY).forEach(t -> {
                    if (t.getSubject().isURI() && t.getObject().isURI()) own.add(t);
                });
            }
            if (own.isEmpty()) {
                Hierarchy h = schemaOnly;
                if (h == null) schemaOnly = h = new Hierarchy(schema());
                return h;
            }
            List<Triple> all = new ArrayList<>(schema());
            all.addAll(own);
            return new Hierarchy(all);
        }

        private static List<Triple> schema() {
            List<Triple> s = schemaStatements;
            if (s == null) {
                List<Triple> list = new ArrayList<>();
                Model schema = Ontologies.schema();
                for (var p : List.of(RDFS.subClassOf, RDFS.subPropertyOf, OWL2.inverseOf)) {
                    for (Statement st : schema.listStatements(null, p, (org.apache.jena.rdf.model.RDFNode) null).toList()) {
                        if (st.getSubject().isURIResource() && st.getObject().isURIResource()) list.add(st.asTriple());
                    }
                }
                schemaStatements = s = List.copyOf(list);
            }
            return s;
        }

        boolean isSubClassOf(Node sub, Node sup) {
            return sub.equals(sup) || superClasses.getOrDefault(sub, Set.of()).contains(sup);
        }

        Set<Node> superClassesOf(Node cls) {
            return superClasses.getOrDefault(cls, Set.of());
        }

        /** Everything {@code a prop b} makes true: (q, false) for {@code a q b}, (q, true) for {@code b q a}; includes prop. */
        List<Entailment> entailed(Node prop) {
            return entailedCache.computeIfAbsent(prop, p -> {
                Map<Entailment, Boolean> seen = new LinkedHashMap<>();
                Deque<Entailment> todo = new ArrayDeque<>(List.of(new Entailment(p, false)));
                while (!todo.isEmpty()) {
                    Entailment next = todo.pop();
                    if (seen.putIfAbsent(next, true) != null) continue;
                    for (Node sup : superProperties.getOrDefault(next.property(), Set.of())) {
                        todo.push(new Entailment(sup, next.inverse()));
                    }
                    for (Node inv : inverses.getOrDefault(next.property(), Set.of())) {
                        todo.push(new Entailment(inv, !next.inverse()));
                    }
                }
                return List.copyOf(seen.keySet());
            });
        }

        /**
         * The reverse of {@link #entailed}: every way a statement of {@code prop} follows from a stated one. (q, false):
         * {@code a q b} gives {@code a prop b}; (q, true): {@code b q a} gives it. Includes (prop, false).
         */
        List<Entailment> entailers(Node prop) {
            Map<Node, List<Entailment>> index = entailers;
            if (index == null) {
                Map<Node, List<Entailment>> result = new HashMap<>();
                Set<Node> known = new LinkedHashSet<>(superProperties.keySet());
                known.addAll(inverses.keySet());
                superProperties.values().forEach(known::addAll);
                for (Node q : known) {
                    for (Entailment e : entailed(q)) {
                        result.computeIfAbsent(e.property(), k -> new ArrayList<>()).add(new Entailment(q, e.inverse()));
                    }
                }
                result.replaceAll((k, v) -> List.copyOf(v));
                entailers = index = Map.copyOf(result);
            }
            return index.getOrDefault(prop, List.of(new Entailment(prop, false)));
        }

        private static void add(Map<Node, Set<Node>> map, Node k, Node v) {
            map.computeIfAbsent(k, x -> new LinkedHashSet<>()).add(v);
        }

        private static Map<Node, Set<Node>> closure(Map<Node, Set<Node>> direct) {
            Map<Node, Set<Node>> result = new HashMap<>();
            for (Node start : direct.keySet()) {
                Set<Node> seen = new LinkedHashSet<>();
                Deque<Node> todo = new ArrayDeque<>(direct.get(start));
                while (!todo.isEmpty()) {
                    Node next = todo.pop();
                    if (next.equals(start) || !seen.add(next)) continue;
                    todo.addAll(direct.getOrDefault(next, Set.of()));
                }
                result.put(start, Set.copyOf(seen));
            }
            return result;
        }
    }

    /** The document's statements and everything they entail. */
    static Graph materialize(Graph raw, Hierarchy hierarchy) {
        Graph inferred = GraphMemFactory.createDefaultGraph();
        raw.find().forEach(t -> {
            for (Triple c : conclusions(t, hierarchy)) inferred.add(c);
        });
        return inferred;
    }

    /** A statement and everything it entails by itself (the statement included). */
    static List<Triple> conclusions(Triple t, Hierarchy hierarchy) {
        List<Triple> result = new ArrayList<>();
        result.add(t);
        Node p = t.getPredicate();
        if (p.equals(TYPE)) {
            if (t.getObject().isURI()) {
                for (Node sup : hierarchy.superClassesOf(t.getObject())) result.add(Triple.create(t.getSubject(), TYPE, sup));
            }
            return result;
        }
        for (Entailment e : hierarchy.entailed(p)) {
            if (!e.inverse()) result.add(Triple.create(t.getSubject(), e.property(), t.getObject()));
            else if (!t.getObject().isLiteral()) result.add(Triple.create(t.getObject(), e.property(), t.getSubject()));
        }
        return result;
    }

    /**
     * Whether a statement of the document entails {@code c}: one of the element's types, for a type; for anything
     * else, a link between the same two elements with a property that entails it, in the right direction. (Each such
     * statement is looked up directly: Jena's graph would find the links between two elements by going through all
     * statements of one of them, which is slow for a behavior with thousands of states.)
     */
    static boolean supported(Triple c, Graph raw, Hierarchy hierarchy) {
        if (c.getPredicate().equals(TYPE)) {
            if (!c.getObject().isURI()) return raw.contains(c);
            return raw.find(c.getSubject(), TYPE, Node.ANY)
                    .filterKeep(t -> t.getObject().isURI() && hierarchy.isSubClassOf(t.getObject(), c.getObject()))
                    .hasNext();
        }
        for (Entailment e : hierarchy.entailers(c.getPredicate())) {
            if (!e.inverse()) {
                if (raw.contains(c.getSubject(), e.property(), c.getObject())) return true;
            } else if (!c.getObject().isLiteral() && raw.contains(c.getObject(), e.property(), c.getSubject())) {
                return true;
            }
        }
        return false;
    }
}
