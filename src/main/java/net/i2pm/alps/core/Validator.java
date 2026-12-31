package net.i2pm.alps.core;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.api.TransitionCondition;
import net.i2pm.alps.api.ValidationIssue;
import net.i2pm.alps.api.ValidationIssue.Severity;
import net.i2pm.alps.api.ValidationOptions;
import net.i2pm.alps.api.ValidationOptions.Check;
import net.i2pm.alps.api.ValidationReport;
import net.i2pm.alps.core.vocab.Alps;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.graph.Node;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.shacl.Shapes;
import org.apache.jena.shacl.ShaclValidator;
import org.apache.jena.shacl.validation.ReportEntry;
import org.apache.jena.vocabulary.OWL2;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Validation of a document (see {@link ValidationOptions} for the groups of checks). Works on the model with
 * inferences, so links count in whichever direction they are stated. Never changes the document.
 */
final class Validator {

    /** Where the SHACL shapes of the STRUCTURE checks are bundled. */
    static final String SHAPES_RESOURCE = "/net/i2pm/alps/validation/pass-shapes.ttl";

    private static final class Holder {
        static final Shapes SHAPES = loadShapes();
        static final List<Resource[]> DISJOINT = disjointPairs(Ontologies.schema());
    }

    /**
     * The broad kinds of element. A link whose property's range falls under one of them must point to an element
     * of that kind; within it, any type is accepted (a subject typed only {@code FullySpecifiedSubject} may well be
     * the {@code StartSubject} a range asks for).
     */
    private static final List<String> KINDS = List.of(
            "PASSProcessModel", "ModelLayer", "Subject", "SubjectBehavior", "State", "Transition",
            "TransitionCondition", "MessageSpecification", "MessageExchange", "PayloadDescription",
            "FunctionSpecification", "DataMappingFunction", "DataTypeDefinition", "InputPoolConstraint",
            "CommunicationChannel", "CommunicationRestriction", "SubjectExecutionMapping", "PassiveObjectLifecycle",
            "POLState", "POLTransition", "POLStateConstraint", "AdditionalAttribute",
            "Simple2DVisualizationPathPoint");

    /** Kinds whose elements a model cannot do without; dangling links to them are warnings. */
    private static final Set<Resource> CORE_KINDS = Set.of(StandardPass.State, StandardPass.Transition,
            StandardPass.Subject, StandardPass.SubjectBehavior, StandardPass.MessageSpecification,
            StandardPass.MessageExchange, StandardPass.TransitionCondition);

    private final GraphDocument doc;
    private final ValidationOptions options;
    private final List<ValidationIssue> issues = new ArrayList<>();

    private Validator(GraphDocument doc, ValidationOptions options) {
        this.doc = doc;
        this.options = options;
    }

    static ValidationReport validate(GraphDocument doc, ValidationOptions options) {
        Objects.requireNonNull(options, "options");
        Validator v = new Validator(doc, options);
        if (options.isEnabled()) {
            if (options.checks().contains(Check.STRUCTURE)) {
                v.structure();
                v.unknownClasses();
                v.ignoredNumbers();
            }
            if (options.checks().contains(Check.CONTRADICTIONS)) v.contradictions();
            if (options.checks().contains(Check.LINK_TYPES)) v.linkTypes();
            if (options.checks().contains(Check.BEHAVIOR)) v.behavior();
            if (options.checks().contains(Check.INTERACTION)) v.interaction();
        }
        List<ValidationIssue> sorted = v.issues.stream().distinct()
                .sorted(Comparator.comparing(ValidationIssue::severity).reversed()
                        .thenComparing(ValidationIssue::rule).thenComparing(ValidationIssue::elementIri)
                        // ties (one element, several findings of a rule) by message, so the order never depends on
                        // Jena's hash order; strings compare by UTF-16 code units (FORMAT.md in alps.conformance)
                        .thenComparing(ValidationIssue::message))
                .toList();
        return new ValidationReport(sorted);
    }

    private void report(Check check, String rule, Severity severity, PassElement element, String message) {
        report(check, rule, severity, element.iri(), describe(element) + ": " + message);
    }

    private void report(Check check, String rule, Severity severity, String iri, String message) {
        if (!options.checks().contains(check) || options.disabledRules().contains(rule)
                || !severity.atLeast(options.minimumSeverity())) {
            return;
        }
        issues.add(new ValidationIssue(severity, rule, check, iri, message));
    }

    private static String describe(PassElement e) {
        String kind = e.getClass().getSimpleName().replace("View", "").replace("GraphElement", "Element");
        return kind + " '" + e.id().orElse(GraphDocument.localName(e.iri())) + "'";
    }

    private String describe(String iri) {
        return doc.element(iri).map(Validator::describe).orElse("<" + iri + ">");
    }

    // ---------------------------------------------------------------- STRUCTURE: SHACL shapes

    private void structure() {
        Model raw = doc.rawModel();
        for (ReportEntry entry : ShaclValidator.get().validate(Holder.SHAPES, doc.model().getGraph()).getEntries()) {
            Node focus = entry.focusNode();
            // Only elements of this document, not individuals of the ontologies
            if (!focus.isURI() || !raw.containsResource(raw.getResource(focus.getURI()))) continue;
            Node source = entry.source();
            String rule = source != null && source.isURI() ? GraphDocument.localName(source.getURI()) : "shape";
            String message = describe(focus.getURI()) + ": " + entry.message();
            if (entry.value() != null) message += " (found " + describeNode(entry.value()) + ")";
            report(Check.STRUCTURE, rule, severity(entry), focus.getURI(), message);
        }
    }

    private String describeNode(Node n) {
        return n.isURI() ? describe(n.getURI()) : n.toString();
    }

    private static Severity severity(ReportEntry entry) {
        String level = entry.severity().level().getURI();
        if (level.endsWith("#Info")) return Severity.INFO;
        if (level.endsWith("#Warning")) return Severity.WARNING;
        return Severity.ERROR;
    }

    private static Shapes loadShapes() {
        try (InputStream in = Validator.class.getResourceAsStream(SHAPES_RESOURCE)) {
            if (in == null) throw new IllegalStateException("Bundled SHACL shapes missing from the jar: " + SHAPES_RESOURCE);
            Model shapes = org.apache.jena.rdf.model.ModelFactory.createDefaultModel();
            RDFParser.source(in).lang(Lang.TURTLE).parse(shapes);
            return Shapes.parse(shapes);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read bundled SHACL shapes", e);
        }
    }

    /** Types in the Standard PASS or ALPS namespace that the ontologies do not define (a typo, or another version). */
    private void unknownClasses() {
        for (Statement s : doc.rawModel().listStatements(null, RDF.type, (RDFNode) null).toList()) {
            if (!s.getSubject().isURIResource() || !inPassNamespace(s.getObject())) continue;
            if (isDefinedClass(s.getResource())) continue;
            String iri = s.getSubject().getURI();
            report(Check.STRUCTURE, "unknown-class", Severity.WARNING, iri, describe(iri) + ": is typed "
                    + s.getResource().getLocalName() + ", which Standard PASS " + "1.1.0 and ALPS 0.9.1 do not define"
                    + " (in the namespace <" + s.getResource().getNameSpace() + ">)");
        }
    }

    /**
     * Values that should be a number but are read as none, so that nobody loses a priority without noticing. The Visio
     * stencils write {@code *} for "unlimited", which is fine as a maximum or an upper bound.
     */
    private void ignoredNumbers() {
        for (PassElement element : doc.elements(PassElement.class)) {
            GraphElement e = (GraphElement) element;
            if (!e.resource().isURIResource()) continue;
            if (e instanceof ModelLayer || e instanceof SubjectBehavior || e instanceof Transition) {
                checkNumber(e, StandardPass.hasPriorityNumber, false);
            } else if (e instanceof Subject) {
                checkNumber(e, StandardPass.hasMaximumSubjectInstanceRestriction, true);
            } else if (e instanceof TransitionCondition) {
                checkNumber(e, StandardPass.hasMultiSendLowerBound, false);
                checkNumber(e, StandardPass.hasMultiSendUpperBound, true);
                checkNumber(e, StandardPass.hasMultiReceiveLowerBound, false);
                checkNumber(e, StandardPass.hasMultiReceiveUpperBound, true);
            }
        }
    }

    private void checkNumber(GraphElement e, Property property, boolean unlimitedAllowed) {
        if (e.integer(property).isPresent() || unlimitedAllowed && e.isUnlimited(property)) return;
        String value = e.string(property).map(text -> '"' + text + '"').orElse(null);
        if (value == null) {  // no literal: a link, or nothing at all
            List<RDFNode> links = doc.model().listObjectsOfProperty(e.resource(), property).toList();
            if (links.isEmpty()) return;
            value = links.stream().filter(RDFNode::isURIResource).map(n -> n.asResource().getURI()).sorted().findFirst()
                    .map(iri -> "<" + iri + ">").orElse("a blank node");
        }
        report(Check.STRUCTURE, "ignored-number", Severity.WARNING, e, property.getLocalName() + " is ignored: " + value
                + " is not a whole number in the digits 0-9 that fits into 32 bits");
    }

    // ---------------------------------------------------------------- CONTRADICTIONS

    private void contradictions() {
        for (PassElement e : doc.elements(PassElement.class)) {
            Resource r = ((GraphElement) e).resource();
            for (Resource[] pair : Holder.DISJOINT) {
                if (doc.hasType(r, pair[0]) && doc.hasType(r, pair[1])) {
                    report(Check.CONTRADICTIONS, "disjoint-types", Severity.ERROR, e,
                            "is both " + pair[0].getLocalName() + " and " + pair[1].getLocalName()
                                    + ", which the ontology declares disjoint");
                }
            }
        }
    }

    private static List<Resource[]> disjointPairs(Model schema) {
        List<Resource[]> pairs = new ArrayList<>();
        for (Statement s : schema.listStatements(null, OWL2.disjointWith, (RDFNode) null).toList()) {
            if (s.getSubject().isURIResource() && s.getObject().isURIResource()) {
                pairs.add(new Resource[] {s.getSubject(), s.getResource()});
            }
        }
        return List.copyOf(pairs);
    }

    // ---------------------------------------------------------------- LINK_TYPES

    private void linkTypes() {
        Model raw = doc.rawModel();
        Model schema = Ontologies.schema();
        for (Statement s : raw.listStatements().toList()) {
            if (!s.getObject().isURIResource() || s.getPredicate().equals(RDF.type)) continue;
            String ns = s.getPredicate().getNameSpace();
            if (!StandardPass.NS.equals(ns) && !Alps.NS.equals(ns)) continue;
            if (!schema.contains(s.getPredicate(), RDF.type, OWL2.ObjectProperty)) continue;
            Optional<PassElement> subject = doc.element(s.getSubject().getURI() == null ? "" : s.getSubject().getURI());
            if (subject.isEmpty()) continue;
            Resource target = s.getResource();
            if (!raw.contains(target, null, (RDFNode) null)) {
                // Ontology individuals (such as send types) are described in the ontology, not the model
                if (schema.contains(target, null, (RDFNode) null)) continue;
                // A dangling link to a core element is a broken model; to anything else (Visio's function
                // definitions, for example) it is usually a reference that was never filled in.
                Severity severity = ranges(s).stream().map(this::kindOf).anyMatch(CORE_KINDS::contains)
                        ? Severity.WARNING : Severity.INFO;
                report(Check.LINK_TYPES, "link-target-missing", severity, subject.get(),
                        s.getPredicate().getLocalName() + " points to <" + target.getURI()
                                + ">, which is not described in this document");
                continue;
            }
            if (hasPassType(target) && !hasKnownPassType(target)) continue;  // reported by unknown-class
            if (!hasPassType(target)) {
                report(Check.LINK_TYPES, "link-target-unknown-type", Severity.INFO, subject.get(),
                        s.getPredicate().getLocalName() + " points to <" + target.getURI()
                                + ">, which has no Standard PASS or ALPS type");
                continue;
            }
            for (Resource range : ranges(s)) {
                Resource expected = kindOf(range);
                if (!doc.hasType(target, expected)) {
                    report(Check.LINK_TYPES, "link-target-kind", Severity.WARNING, subject.get(),
                            s.getPredicate().getLocalName() + " should point to a " + expected.getLocalName()
                                    + ", but points to " + describe(target.getURI()));
                }
            }
        }
    }

    private static List<Resource> ranges(Statement s) {
        return Ontologies.schema().listObjectsOfProperty(s.getPredicate(), RDFS.range).toList().stream()
                .filter(RDFNode::isURIResource).map(RDFNode::asResource).toList();
    }

    private boolean hasPassType(Resource r) {
        return doc.model().listObjectsOfProperty(r, RDF.type).toList().stream().anyMatch(Validator::inPassNamespace);
    }

    private boolean hasKnownPassType(Resource r) {
        return doc.model().listObjectsOfProperty(r, RDF.type).toList().stream()
                .anyMatch(t -> inPassNamespace(t) && isDefinedClass(t.asResource()));
    }

    private static boolean inPassNamespace(RDFNode type) {
        if (!type.isURIResource()) return false;
        String ns = type.asResource().getNameSpace();
        return StandardPass.NS.equals(ns) || Alps.NS.equals(ns);
    }

    private static boolean isDefinedClass(Resource type) {
        return Ontologies.schema().contains(type, RDF.type, OWL2.Class);
    }

    /** The broad kind a range belongs to (see {@link #KINDS}), or the range itself. */
    private Resource kindOf(Resource range) {
        for (String name : KINDS) {
            for (String ns : List.of(StandardPass.NS, Alps.NS)) {
                Resource kind = Ontologies.schema().getResource(ns + name);
                if (Ontologies.schema().contains(kind, RDF.type, OWL2.Class)
                        && (kind.equals(range) || doc.isSubClassOf(range, kind))) {
                    return kind;
                }
            }
        }
        return range;
    }

    // ---------------------------------------------------------------- BEHAVIOR

    private void behavior() {
        for (State s : doc.elements(State.class)) {
            if (s.behavior().isEmpty()) {
                report(Check.BEHAVIOR, "state-without-behavior", Severity.ERROR, s, "belongs to no subject behavior");
            }
        }
        for (Transition t : doc.elements(Transition.class)) {
            if (t.behavior().isEmpty()) {
                report(Check.BEHAVIOR, "transition-without-behavior", Severity.ERROR, t,
                        "belongs to no subject behavior");
            }
            Optional<SubjectBehavior> from = t.source().flatMap(State::behavior);
            Optional<SubjectBehavior> to = t.target().flatMap(State::behavior);
            if (from.isPresent() && to.isPresent() && !from.equals(to)) {
                report(Check.BEHAVIOR, "transition-crosses-behaviors", Severity.ERROR, t,
                        "connects states of two different behaviors");
            }
        }
        for (SubjectBehavior b : doc.elements(SubjectBehavior.class)) {
            checkStates(b);
        }
        for (Subject s : doc.elements(Subject.class)) {
            if (s.kind() == Subject.Kind.FULLY_SPECIFIED && s.behaviors().isEmpty()) {
                report(Check.BEHAVIOR, "subject-without-behavior", Severity.WARNING, s,
                        "is fully specified but has no behavior");
            }
            long base = s.behaviors().stream().filter(b -> b.kind() == SubjectBehavior.Kind.BASE).count();
            if (base > 1) {
                report(Check.BEHAVIOR, "subject-base-behaviors", Severity.ERROR, s,
                        "has " + base + " base behaviors; a subject has at most one");
            }
        }
    }

    private void checkStates(SubjectBehavior b) {
        List<State> states = b.states().stream().filter(s -> !nested(s)).toList();
        if (!states.isEmpty() && b.endStates().isEmpty() && b.kind() != SubjectBehavior.Kind.GUARD) {
            report(Check.BEHAVIOR, "behavior-without-end-state", Severity.INFO, b, "has no end state");
        }
        Optional<State> initial = b.initialState();
        if (initial.isEmpty() && !states.isEmpty()) {
            report(Check.BEHAVIOR, "behavior-without-initial-state", Severity.ERROR, b,
                    "has states but no initial state");
        }
        if (initial.isPresent()) {
            Set<State> reached = reachable(initial.get());
            for (State s : states) {
                if (!reached.contains(s)) {
                    report(Check.BEHAVIOR, "state-unreachable", Severity.WARNING, s,
                            "cannot be reached from the initial state of its behavior");
                }
            }
        }
        for (State s : states) {
            List<Transition> out = s.outgoingTransitions();
            if (out.isEmpty() && !s.isEndState() && s.kind() != State.Kind.RETURN_TO_ORIGIN) {
                report(Check.BEHAVIOR, "state-dead-end", Severity.WARNING, s,
                        "has no outgoing transition and is not an end state");
            }
            for (Transition t : out) {
                Transition.Kind k = t.kind();
                if (s.kind() == State.Kind.SEND && !Set.of(Transition.Kind.SEND, Transition.Kind.SENDING_FAILED,
                        Transition.Kind.TIME, Transition.Kind.USER_CANCEL).contains(k)) {
                    report(Check.BEHAVIOR, "send-state-transition", Severity.WARNING, t,
                            "leaves a send state but is a " + k + " transition");
                }
                if (s.kind() == State.Kind.RECEIVE && !Set.of(Transition.Kind.RECEIVE, Transition.Kind.TIME,
                        Transition.Kind.USER_CANCEL).contains(k)) {
                    report(Check.BEHAVIOR, "receive-state-transition", Severity.WARNING, t,
                            "leaves a receive state but is a " + k + " transition");
                }
            }
        }
    }

    /** States inside another state (choice segment paths, group states) are reached through their container. */
    private static boolean nested(State s) {
        return s.containers().stream().anyMatch(c -> c instanceof State);
    }

    private static Set<State> reachable(State start) {
        Set<State> seen = new HashSet<>();
        Deque<State> todo = new ArrayDeque<>(List.of(start));
        while (!todo.isEmpty()) {
            State s = todo.pop();
            if (!seen.add(s)) continue;
            for (Transition t : s.outgoingTransitions()) t.target().ifPresent(todo::push);
            // Entering a state enters the states nested in it
            todo.addAll(s.innerStates());
        }
        return seen;
    }

    // ---------------------------------------------------------------- INTERACTION

    private record Communication(Subject subject, Subject partner, MessageSpecification message) { }

    private void interaction() {
        for (PassProcessModel m : doc.processModels()) {
            if (m.startSubjects().isEmpty() && !m.elements(Subject.class).isEmpty()) {
                // Info only: the PASS tools do not export start subjects so far
                report(Check.INTERACTION, "model-without-start-subject", Severity.INFO, m, "has no start subject");
            }
        }
        List<Transition> sends = new ArrayList<>();
        List<Transition> receives = new ArrayList<>();
        for (Transition t : doc.elements(Transition.class)) {
            if (t.kind() == Transition.Kind.SEND) sends.add(t);
            if (t.kind() == Transition.Kind.RECEIVE) receives.add(t);
        }
        Set<Communication> sent = new HashSet<>();
        Set<Communication> received = new HashSet<>();
        for (Transition t : sends) sent.addAll(communications(t));
        for (Transition t : receives) received.addAll(communications(t));

        for (Transition t : sends) {
            communication(t).ifPresent(c -> {
                if (hasBehavior(c.partner()) && !matches(t, received)) {
                    report(Check.INTERACTION, "send-without-receive", Severity.WARNING, t,
                            "sends " + describe(c.message()) + " to " + describe(c.partner())
                                    + ", whose behaviors never receive it from " + describe(c.subject()));
                }
            });
        }
        for (Transition t : receives) {
            communication(t).ifPresent(c -> {
                if (hasBehavior(c.partner()) && !matches(t, sent)) {
                    report(Check.INTERACTION, "receive-without-send", Severity.WARNING, t,
                            "receives " + describe(c.message()) + " from " + describe(c.partner())
                                    + ", whose behaviors never send it to " + describe(c.subject()));
                }
            });
        }
        for (MessageExchange x : doc.elements(MessageExchange.class)) {
            if (x.sender().isEmpty() || x.receiver().isEmpty() || x.messageType().isEmpty()) continue;
            Communication c = new Communication(x.sender().get(), x.receiver().get(), x.messageType().get());
            boolean used = sent.contains(c)
                    || received.contains(new Communication(c.partner(), c.subject(), c.message()));
            if (!used && (hasBehavior(c.subject()) || hasBehavior(c.partner()))) {
                report(Check.INTERACTION, "exchange-unused", Severity.INFO, x,
                        "no send or receive transition exchanges this message");
            }
        }
        for (TransitionCondition condition : doc.elements(TransitionCondition.class)) {
            checkConditionExchange(condition);
        }
    }

    /** Who communicates with whom about which message, seen from the transition's subject. */
    private static Optional<Communication> communication(Transition t) {
        Optional<Subject> subject = t.behavior().flatMap(SubjectBehavior::subject);
        if (subject.isEmpty() || t.partner().isEmpty() || t.messageType().isEmpty()) return Optional.empty();
        return Optional.of(new Communication(subject.get(), t.partner().get(), t.messageType().get()));
    }

    /** The same for every subject that lists the behavior: an extension and the subject it extends may both do. */
    private static List<Communication> communications(Transition t) {
        if (t.behavior().isEmpty() || t.partner().isEmpty() || t.messageType().isEmpty()) return List.of();
        return ((SubjectBehaviorView) t.behavior().get()).owners().stream()
                .map(s -> new Communication(s, t.partner().get(), t.messageType().get())).toList();
    }

    /** Whether the partner of a transition has a transition for the same message with one of the transition's subjects. */
    private static boolean matches(Transition t, Set<Communication> communications) {
        return communications(t).stream().anyMatch(c -> matches(c.partner(), c.subject(), c.message(), communications));
    }

    /** Whether {@code subject} (or a subject it stands for) communicates {@code message} with {@code partner}. */
    private static boolean matches(Subject subject, Subject partner, MessageSpecification message,
                                   Set<Communication> communications) {
        for (Communication c : communications) {
            if (c.message().equals(message) && same(c.subject(), subject) && same(c.partner(), partner)) return true;
        }
        return false;
    }

    /** The same subject, or one an interface subject stands for. */
    private static boolean same(Subject a, Subject b) {
        return a.equals(b) || a.referencedSubject().map(b::equals).orElse(false)
                || b.referencedSubject().map(a::equals).orElse(false);
    }

    /** Subjects without behavior (interface subjects, for example) cannot be checked for matching transitions. */
    private static boolean hasBehavior(Subject s) {
        return !s.behaviors().isEmpty();
    }

    private void checkConditionExchange(TransitionCondition condition) {
        Optional<MessageExchange> exchange = condition.messageExchange();
        if (exchange.isEmpty()) return;
        MessageExchange x = exchange.get();
        List<String> problems = new ArrayList<>();
        if (condition.messageType().isPresent() && x.messageType().isPresent()
                && !condition.messageType().equals(x.messageType())) {
            problems.add("its message is " + describe(condition.messageType().get()) + ", the exchange's "
                    + describe(x.messageType().get()));
        }
        boolean send = condition.kind() == TransitionCondition.Kind.SEND;
        boolean receive = condition.kind() == TransitionCondition.Kind.RECEIVE;
        Optional<Subject> partnerInExchange = send ? x.receiver() : receive ? x.sender() : Optional.empty();
        if (condition.partner().isPresent() && partnerInExchange.isPresent()
                && !same(condition.partner().get(), partnerInExchange.get())) {
            problems.add("its partner is " + describe(condition.partner().get()) + ", the exchange's "
                    + describe(partnerInExchange.get()));
        }
        if (!problems.isEmpty()) {
            report(Check.INTERACTION, "condition-exchange-mismatch", Severity.ERROR, condition,
                    "disagrees with its message exchange " + describe(x) + ": " + String.join("; ", problems));
        }
    }
}
