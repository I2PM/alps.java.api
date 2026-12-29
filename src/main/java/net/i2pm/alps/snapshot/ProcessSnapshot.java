package net.i2pm.alps.snapshot;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;

/**
 * An immutable copy of one process model in plain Java objects, for fast runtime use such as a workflow engine or
 * a simulator: no RDF, no inference and no lookups in a graph, just objects that point to each other
 * ({@code state.outgoingTransitions()}, {@code transition.target()}, {@code transition.partner()}, ...).
 * <p>
 * Create one with {@link PassProcessModel#snapshot()}. It copies subjects, behaviors, states, transitions
 * (with what their conditions say), message specifications and message exchanges, each with its IDs, labels,
 * types and literal values. It does not change when the document changes afterwards: take a new snapshot then.
 * Snapshots are immutable and can be shared between threads. Lists are sorted by IRI, so the same model always
 * gives the same order.
 * <p>
 * Layers are flattened: the snapshot holds the elements of all layers of the model. Links to elements outside
 * the model (a partner in another model, for example) are left empty.
 */
public final class ProcessSnapshot {

    private final String iri;
    private final String id;
    private final List<SubjectSnapshot> subjects;
    private final List<SubjectSnapshot> startSubjects;
    private final List<MessageSpecificationSnapshot> messages;
    private final List<MessageExchangeSnapshot> messageExchanges;
    private final Map<String, ElementSnapshot> byIri;

    private ProcessSnapshot(String iri, String id, List<SubjectSnapshot> subjects, List<SubjectSnapshot> startSubjects,
                            List<MessageSpecificationSnapshot> messages, List<MessageExchangeSnapshot> messageExchanges,
                            Map<String, ElementSnapshot> byIri) {
        this.iri = iri;
        this.id = id;
        this.subjects = subjects;
        this.startSubjects = startSubjects;
        this.messages = messages;
        this.messageExchanges = messageExchanges;
        this.byIri = byIri;
    }

    /** Copies a process model. {@link PassProcessModel#snapshot()} calls this. */
    public static ProcessSnapshot of(PassProcessModel model) {
        return new Builder(model).build();
    }

    /** The process model's IRI. */
    public String iri() {
        return iri;
    }

    /** The process model's ID. */
    public Optional<String> id() {
        return Optional.ofNullable(id);
    }

    public List<SubjectSnapshot> subjects() {
        return subjects;
    }

    /** The subjects an instance of the process starts with. */
    public List<SubjectSnapshot> startSubjects() {
        return startSubjects;
    }

    public List<MessageSpecificationSnapshot> messageSpecifications() {
        return messages;
    }

    public List<MessageExchangeSnapshot> messageExchanges() {
        return messageExchanges;
    }

    /** Any element of the snapshot by IRI. */
    public Optional<ElementSnapshot> element(String iri) {
        return Optional.ofNullable(byIri.get(iri));
    }

    /** An element of a given kind by IRI, e.g. {@code element(iri, StateSnapshot.class)}. */
    public <T extends ElementSnapshot> Optional<T> element(String iri, Class<T> kind) {
        return element(iri).filter(kind::isInstance).map(kind::cast);
    }

    /** The subject with the given ID. */
    public Optional<SubjectSnapshot> subject(String id) {
        return subjects.stream().filter(s -> s.id().map(id::equals).orElse(false)).findFirst();
    }

    /** The message specification with the given ID. */
    public Optional<MessageSpecificationSnapshot> messageSpecification(String id) {
        return messages.stream().filter(m -> m.id().map(id::equals).orElse(false)).findFirst();
    }

    /** How many elements the snapshot holds. */
    public int size() {
        return byIri.size();
    }

    /**
     * The receive transitions that can take the message a send transition sends: in the behaviors of its
     * receiver, receiving the same message from the sending subject (or from any sender, if they name none).
     */
    public List<TransitionSnapshot> matchingReceives(TransitionSnapshot send) {
        return counterparts(send, TransitionSnapshot::isReceive);
    }

    /** The send transitions whose message a receive transition can take (see {@link #matchingReceives}). */
    public List<TransitionSnapshot> matchingSends(TransitionSnapshot receive) {
        return counterparts(receive, TransitionSnapshot::isSend);
    }

    private List<TransitionSnapshot> counterparts(TransitionSnapshot t,
                                                  java.util.function.Predicate<TransitionSnapshot> kind) {
        List<SubjectSnapshot> own = t.behavior().map(b -> b.owners).orElse(List.of());
        if (t.partner().isEmpty() || t.messageType().isEmpty() || own.isEmpty()) return List.of();
        List<TransitionSnapshot> result = new ArrayList<>();
        for (SubjectBehaviorSnapshot b : t.partner().get().behaviors()) {
            for (TransitionSnapshot other : b.transitions()) {
                if (kind.test(other) && other.messageType().equals(t.messageType())
                        && other.partner().map(p -> own.stream().anyMatch(s -> same(p, s))).orElse(true)) {
                    result.add(other);
                }
            }
        }
        return List.copyOf(result);
    }

    private static boolean same(SubjectSnapshot a, SubjectSnapshot b) {
        return a.equals(b) || a.referencedSubject().map(b::equals).orElse(false)
                || b.referencedSubject().map(a::equals).orElse(false);
    }

    @Override
    public String toString() {
        return "ProcessSnapshot " + id().orElse(iri) + " (" + subjects.size() + " subjects, " + size() + " elements)";
    }

    // ---------------------------------------------------------------- building

    /** Copies the model in two passes: first every element, then the links between them. */
    private static final class Builder {

        private final PassProcessModel model;
        private final Map<String, ElementSnapshot> byIri = new LinkedHashMap<>();
        private final Map<String, SubjectSnapshot> subjects = new HashMap<>();
        private final Map<String, SubjectBehaviorSnapshot> behaviors = new HashMap<>();
        private final Map<String, StateSnapshot> states = new HashMap<>();
        private final Map<String, TransitionSnapshot> transitions = new HashMap<>();
        private final Map<String, MessageSpecificationSnapshot> messages = new HashMap<>();
        private final Map<String, MessageExchangeSnapshot> exchanges = new HashMap<>();

        Builder(PassProcessModel model) {
            this.model = model;
        }

        ProcessSnapshot build() {
            List<Subject> subjectViews = model.elements(Subject.class);
            List<SubjectBehavior> behaviorViews = model.elements(SubjectBehavior.class);
            List<State> stateViews = model.elements(State.class);
            List<Transition> transitionViews = model.elements(Transition.class);
            List<MessageSpecification> messageViews = model.elements(MessageSpecification.class);
            List<MessageExchange> exchangeViews = model.elements(MessageExchange.class);

            copy(subjectViews, subjects, SubjectSnapshot::new);
            copy(behaviorViews, behaviors, SubjectBehaviorSnapshot::new);
            copy(stateViews, states, StateSnapshot::new);
            copy(transitionViews, transitions, TransitionSnapshot::new);
            copy(messageViews, messages, MessageSpecificationSnapshot::new);
            copy(exchangeViews, exchanges, MessageExchangeSnapshot::new);

            for (Subject s : subjectViews) {
                SubjectSnapshot snap = subjects.get(s.iri());
                snap.behaviors = all(s.behaviors(), behaviors);
                for (SubjectBehaviorSnapshot b : snap.behaviors) b.owners.add(snap);
                snap.baseBehavior = one(s.baseBehavior(), behaviors);
                snap.incoming = all(s.incomingMessageExchanges(), exchanges);
                snap.outgoing = all(s.outgoingMessageExchanges(), exchanges);
                snap.referencedSubject = one(s.referencedSubject(), subjects);
                snap.extendedSubject = one(s.extendedSubject(), subjects);
            }
            for (SubjectBehavior b : behaviorViews) {
                SubjectBehaviorSnapshot snap = behaviors.get(b.iri());
                snap.subject = one(b.subject(), subjects);
                snap.states = all(b.states(), states);
                snap.transitions = all(b.transitions(), transitions);
                snap.initialState = one(b.initialState(), states);
                snap.endStates = all(b.endStates(), states);
            }
            for (State s : stateViews) {
                StateSnapshot snap = states.get(s.iri());
                snap.behavior = one(s.behavior(), behaviors);
                snap.outgoing = all(s.outgoingTransitions(), transitions);
                snap.incoming = all(s.incomingTransitions(), transitions);
                snap.macroBehavior = one(s.macroBehavior(), behaviors);
                snap.innerStates = all(s.innerStates(), states);
                snap.initialInnerState = one(s.initialInnerState(), states);
                snap.containingState = one(s.containers().stream().filter(c -> c instanceof State).findFirst(), states);
            }
            for (Transition t : transitionViews) {
                TransitionSnapshot snap = transitions.get(t.iri());
                snap.behavior = one(t.behavior(), behaviors);
                snap.source = one(t.source(), states);
                snap.target = one(t.target(), states);
                snap.message = one(t.messageType(), messages);
                snap.partner = one(t.partner(), subjects);
                snap.messageExchange = one(t.condition().flatMap(c -> c.messageExchange()), exchanges);
            }
            for (MessageExchange x : exchangeViews) {
                MessageExchangeSnapshot snap = exchanges.get(x.iri());
                snap.sender = one(x.sender(), subjects);
                snap.receiver = one(x.receiver(), subjects);
                snap.message = one(x.messageType(), messages);
            }
            List<SubjectSnapshot> start = all(model.startSubjects(), subjects);
            return new ProcessSnapshot(model.iri(), model.id().orElse(null), sorted(subjects), start,
                    sorted(messages), sorted(exchanges), Map.copyOf(byIri));
        }

        private <V extends PassElement, S extends ElementSnapshot> void copy(List<V> views, Map<String, S> into,
                                                                             Function<V, S> factory) {
            for (V v : views) {
                if (byIri.containsKey(v.iri())) continue;  // an element with two kinds keeps the first
                S snap = factory.apply(v);
                into.put(v.iri(), snap);
                byIri.put(v.iri(), snap);
            }
        }

        private static <S extends ElementSnapshot> List<S> all(List<? extends PassElement> views, Map<String, S> map) {
            return views.stream().map(v -> map.get(v.iri())).filter(java.util.Objects::nonNull).distinct()
                    .sorted(Comparator.comparing(ElementSnapshot::iri)).toList();
        }

        private static <S extends ElementSnapshot> S one(Optional<? extends PassElement> view, Map<String, S> map) {
            return view.map(v -> map.get(v.iri())).orElse(null);
        }

        private static <S extends ElementSnapshot> List<S> sorted(Map<String, S> map) {
            return map.values().stream().sorted(Comparator.comparing(ElementSnapshot::iri)).toList();
        }
    }
}
