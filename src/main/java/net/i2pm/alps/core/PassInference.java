package net.i2pm.alps.core;

import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.reasoner.Reasoner;
import org.apache.jena.reasoner.rulesys.GenericRuleReasoner;
import org.apache.jena.reasoner.rulesys.Rule;
import org.apache.jena.vocabulary.OWL2;
import org.apache.jena.vocabulary.RDFS;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The inferences every document gets over the bundled ontologies: class and property hierarchies (as in RDFS,
 * without domain and range) and the inverse of every {@code owl:inverseOf} pair.
 * <p>
 * With the inverses, a link can be read from either end however the file stated it: a state's outgoing
 * transitions are found whether the file says {@code state hasOutgoingTransition t} or {@code t hasSourceState
 * state}. PASS tools usually write only one direction, and the ontology does not require both.
 * <p>
 * Because a link can be stated in several ways, removing it must remove every stated form, or the inference
 * would bring it back: {@link #entailers(Property)} says which those are.
 */
final class PassInference {

    private static final String RULES = """
            [subClassTransitive: (?a rdfs:subClassOf ?b), (?b rdfs:subClassOf ?c) -> (?a rdfs:subClassOf ?c)]
            [subPropertyTransitive: (?a rdfs:subPropertyOf ?b), (?b rdfs:subPropertyOf ?c) -> (?a rdfs:subPropertyOf ?c)]
            [type: (?x rdf:type ?c), (?c rdfs:subClassOf ?d) -> (?x rdf:type ?d)]
            [subProperty: (?s ?p ?o), (?p rdfs:subPropertyOf ?q) -> (?s ?q ?o)]
            [inverse: (?s ?p ?o), (?p owl:inverseOf ?q), notLiteral(?o) -> (?o ?q ?s)]
            [inverseBack: (?s ?p ?o), (?q owl:inverseOf ?p), notLiteral(?o) -> (?o ?q ?s)]
            """;

    /** A way of stating a link: with {@code property}, in the same or in the opposite direction. */
    record Source(Property property, boolean inverse) { }

    private static final class Holder {
        static final Reasoner REASONER = createReasoner();
        static final Map<Property, Set<Source>> ENTAILED = entailedIndex(Ontologies.schema());
        static final Map<Property, Set<Source>> ENTAILERS = reverse(ENTAILED);
        static final Set<Resource> WITH_INVERSE = withInverse(Ontologies.schema());
    }

    private PassInference() { }

    /** The reasoner, already bound to the bundled ontologies. */
    static Reasoner reasoner() {
        return Holder.REASONER;
    }

    /**
     * Every way to state a link of {@code property}: a statement {@code a r b} with a returned {@code Source(r,
     * false)}, or {@code b r a} with {@code Source(r, true)}, makes {@code a property b} true. Includes {@code
     * property} itself.
     */
    static Set<Source> entailers(Property property) {
        Set<Source> result = new LinkedHashSet<>(Holder.ENTAILERS.getOrDefault(property, Set.of()));
        result.add(new Source(property, false));
        return result;
    }

    /**
     * Everything a statement {@code a property b} makes true: {@code Source(q, false)} for {@code a q b}, {@code
     * Source(q, true)} for {@code b q a}. Includes {@code property} itself.
     */
    static Set<Source> entailed(Property property) {
        return Holder.ENTAILED.getOrDefault(property, Set.of(new Source(property, false)));
    }

    /** Whether the ontologies declare an inverse for {@code property}. */
    static boolean hasInverse(Property property) {
        return Holder.WITH_INVERSE.contains(property);
    }

    private static Set<Resource> withInverse(Model schema) {
        Set<Resource> result = new LinkedHashSet<>();
        for (Statement s : schema.listStatements(null, OWL2.inverseOf, (Resource) null).toList()) {
            if (!s.getObject().isURIResource()) continue;
            result.add(s.getSubject());
            result.add(s.getResource());
        }
        return Set.copyOf(result);
    }

    private static Reasoner createReasoner() {
        GenericRuleReasoner reasoner = new GenericRuleReasoner(Rule.parseRules(RULES));
        reasoner.setMode(GenericRuleReasoner.FORWARD_RETE);
        return reasoner.bindSchema(Ontologies.schema());
    }

    /** For each property with super-properties or inverses, everything a statement of it entails. */
    private static Map<Property, Set<Source>> entailedIndex(Model schema) {
        Map<Resource, Set<Resource>> superProperties = new HashMap<>();
        Map<Resource, Set<Resource>> inverses = new HashMap<>();
        for (Statement s : schema.listStatements(null, RDFS.subPropertyOf, (Resource) null).toList()) {
            if (s.getObject().isURIResource()) add(superProperties, s.getSubject(), s.getResource());
        }
        for (Statement s : schema.listStatements(null, OWL2.inverseOf, (Resource) null).toList()) {
            if (!s.getObject().isURIResource()) continue;
            add(inverses, s.getSubject(), s.getResource());
            add(inverses, s.getResource(), s.getSubject());
        }
        Set<Resource> properties = new LinkedHashSet<>(superProperties.keySet());
        properties.addAll(inverses.keySet());

        Map<Property, Set<Source>> index = new HashMap<>();
        for (Resource r : properties) {
            Property stated = schema.createProperty(r.getURI());
            // Everything "a r b" entails, as (property, reversed?) pairs, to a fixpoint.
            Set<Source> entailed = new LinkedHashSet<>();
            Deque<Source> todo = new ArrayDeque<>(List.of(new Source(stated, false)));
            while (!todo.isEmpty()) {
                Source next = todo.pop();
                if (!entailed.add(next)) continue;
                for (Resource sup : superProperties.getOrDefault(next.property(), Set.of())) {
                    todo.push(new Source(schema.createProperty(sup.getURI()), next.inverse()));
                }
                for (Resource inv : inverses.getOrDefault(next.property(), Set.of())) {
                    todo.push(new Source(schema.createProperty(inv.getURI()), !next.inverse()));
                }
            }
            index.put(stated, Set.copyOf(entailed));
        }
        return Map.copyOf(index);
    }

    /** From "what does r entail" to "what entails p". */
    private static Map<Property, Set<Source>> reverse(Map<Property, Set<Source>> entailedIndex) {
        Map<Property, Set<Source>> index = new HashMap<>();
        entailedIndex.forEach((stated, entailed) -> {
            for (Source e : entailed) {
                index.computeIfAbsent(e.property(), k -> new LinkedHashSet<>()).add(new Source(stated, e.inverse()));
            }
        });
        index.replaceAll((k, v) -> Set.copyOf(v));
        return Map.copyOf(index);
    }

    private static void add(Map<Resource, Set<Resource>> map, Resource key, Resource value) {
        map.computeIfAbsent(key, k -> new LinkedHashSet<>()).add(value);
    }
}
