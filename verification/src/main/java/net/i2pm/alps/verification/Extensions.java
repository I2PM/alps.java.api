package net.i2pm.alps.verification;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.RdfFormat;
import net.i2pm.alps.api.SaveOptions;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.api.Transition.AlpsType;
import net.i2pm.alps.vocab.Alps;
import net.i2pm.alps.vocab.StandardPass;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Combines subjects with their extensions (rules E1 to E5): the result is a copy of the document in which every extended
 * subject has one behavior, with everything its extensions add and replace. The original is not changed.
 */
final class Extensions {

    /** The combined models. {@code names} leads from elements that are gone to those that stand for them. */
    record Result(PassDocument document, Map<String, String> names, List<Remark> remarks) { }

    record Remark(String rule, Kind kind, PassElement element, String message) {
        enum Kind { ERROR, NOT_CHECKED, NOTE }
    }

    /** One statement of the document, with its terms as N-Triples writes them. */
    private record Triple(String s, String p, String o) { }

    /** A transition that leaves a state in the combined behavior, and how deep the extension is that it comes from (base: 0). */
    private record Exit(Transition transition, Subject from, int depth) { }

    private static final String TYPE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#type";

    /** What an extension hands over to the subject it extends. */
    private static final Set<String> SUBJECT_KEEPS = Set.of(Alps.implements_, StandardPass.contains, StandardPass.containsBehavior,
            StandardPass.hasMessageExchange, StandardPass.hasIncomingMessageExchange, StandardPass.hasOutgoingMessageExchange);
    private static final Set<String> REFERENCE_KEEPS = Set.of(Alps.implements_, StandardPass.hasOutgoingTransition,
            StandardPass.hasIncomingTransition);
    private static final Set<String> BEHAVIOR_ENDS = Set.of(StandardPass.hasInitialState, StandardPass.hasEndState);

    private final PassDocument document;
    private final List<PassProcessModel> models;
    private final Map<String, String> names = new LinkedHashMap<>();
    private final List<Remark> remarks = new ArrayList<>();
    private final Map<String, List<Exit>> exits = new HashMap<>();
    /** Changes, applied to the statements one after the other. */
    private Set<Triple> triples;

    private Extensions(PassDocument document, List<PassProcessModel> models) {
        this.document = document;
        this.models = models;
    }

    /** Whether a subject extends another one with normal behavior or messages, not only with macros and guards. */
    static boolean isExtension(Subject s) {
        return s.kind() == Subject.Kind.EXTENSION && !SubjectCheck.isProvider(s);
    }

    /**
     * @param without layers to leave out, by IRI, ID or label
     * @param targets for the targets of {@code implements}: what stands for elements of the specification that are gone
     */
    static Result combine(PassDocument document, List<PassProcessModel> models, Collection<String> without, Map<String, String> targets) {
        Set<ModelLayer> left = new LinkedHashSet<>();
        for (PassProcessModel m : models) {
            for (ModelLayer l : m.layers()) {
                if (without.contains(l.iri()) || l.id().filter(without::contains).isPresent()
                        || l.labels().values().stream().anyMatch(without::contains)) left.add(l);
            }
        }
        if (!left.isEmpty()) document = withoutLayers(document, left);
        List<PassProcessModel> current = same(document, models);
        Extensions e = new Extensions(document, current);
        boolean extended = current.stream().flatMap(m -> m.subjects().stream()).anyMatch(Extensions::isExtension);
        boolean renamed = !targets.isEmpty() && current.stream().flatMap(m -> m.elements(PassElement.class).stream())
                .anyMatch(x -> Context.implemented(x).stream().anyMatch(targets::containsKey));
        if (!extended && !renamed) return new Result(document, Map.of(), List.of());
        e.triples = read(document);
        if (extended) e.run();
        e.rename(Map.copyOf(targets), Set.of(Alps.implements_));
        // In one document, Y may link to what the extensions of X replaced.
        e.rename(e.names, Set.of(Alps.implements_));
        return new Result(write(document, e.triples), e.names, e.remarks);
    }

    /** A copy of a document with additional {@code implements} links, by the IRI of the element that gets them. */
    static PassDocument withLinks(PassDocument document, Map<String, Set<String>> links) {
        Set<Triple> triples = read(document);
        links.forEach((from, targets) -> targets.forEach(to -> triples.add(new Triple(term(from), term(Alps.implements_), term(to)))));
        return write(document, triples);
    }

    /**
     * A copy of a document in which every transition without a target leads to a placeholder of its own: where it leads is
     * open (rule B28). This holds for all behaviors of a specification, and for those of abstract subjects in other models. A
     * flow restrictor needs its target, and a target that is named but not there is a mistake.
     */
    static PassDocument withOpenTargets(PassDocument document, List<PassProcessModel> models, Collection<PassProcessModel> specifications) {
        Map<Transition, SubjectBehavior> open = new LinkedHashMap<>();
        for (PassProcessModel m : same(document, models)) {
            boolean specification = specifications.stream().anyMatch(s -> s.iri().equals(m.iri()));
            for (Subject s : m.subjects()) {
                if (!specification && !s.isAbstract()) continue;
                for (SubjectBehavior b : s.behaviors()) {
                    b.transitions().stream().filter(t -> t.source().isPresent() && t.target().isEmpty())
                            .filter(t -> t.alpsType() != AlpsType.FLOW_RESTRICTOR).forEach(t -> open.put(t, b));
                }
            }
        }
        if (open.isEmpty()) return document;
        Set<Triple> triples = read(document);
        open.keySet().removeIf(t -> triples.stream().anyMatch(x -> x.s().equals(term(t.iri())) && x.p().equals(term(StandardPass.hasTargetState))
                || x.o().equals(term(t.iri())) && x.p().equals(term(StandardPass.hasIncomingTransition))));
        open.forEach((t, b) -> {
            String placeholder = term(t.iri() + "-open-target");
            triples.add(new Triple(placeholder, term(TYPE), term(Alps.StatePlaceHolder)));
            triples.add(new Triple(placeholder, term(StandardPass.hasModelComponentLabel), "\"anywhere\""));
            triples.add(new Triple(term(t.iri()), term(StandardPass.hasTargetState), placeholder));
            triples.add(new Triple(term(b.iri()), term(StandardPass.contains), placeholder));
            // Inside a path of a choice segment, it leads anywhere in this path.
            BehaviorCheck.states(b).stream().filter(p -> p.kind() == State.Kind.CHOICE_SEGMENT_PATH && p.innerStates().contains(t.source().orElseThrow()))
                    .forEach(p -> triples.add(new Triple(term(p.iri()), term(StandardPass.contains), placeholder)));
        });
        return write(document, triples);
    }

    static List<PassProcessModel> same(PassDocument document, List<PassProcessModel> models) {
        return models.stream().map(m -> document.processModels().stream().filter(n -> n.iri().equals(m.iri())).findFirst().orElseThrow()).toList();
    }

    // ---------------------------------------------------------------- statements

    private static Set<Triple> read(PassDocument document) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try {
            document.save(out, RdfFormat.N_TRIPLES, SaveOptions.defaults());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        Set<Triple> result = new LinkedHashSet<>();
        for (String line : out.toString(StandardCharsets.UTF_8).split("\n")) {
            if (line.isBlank() || line.startsWith("#")) continue;
            int a = line.indexOf(' ');
            int b = line.indexOf(' ', a + 1);
            result.add(new Triple(line.substring(0, a), line.substring(a + 1, b), line.substring(b + 1, line.lastIndexOf('.')).strip()));
        }
        return result;
    }

    private static PassDocument write(PassDocument original, Set<Triple> triples) {
        StringBuilder sb = new StringBuilder();
        for (Triple t : triples) sb.append(t.s()).append(' ').append(t.p()).append(' ').append(t.o()).append(" .\n");
        try {
            return PassDocument.load(new ByteArrayInputStream(sb.toString().getBytes(StandardCharsets.UTF_8)), RdfFormat.N_TRIPLES, original.baseIri());
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    private static String term(String iri) {
        return "<" + iri + ">";
    }

    /** Replaces objects, for all properties or only some. */
    private void rename(Map<String, String> map, Set<String> properties) {
        if (map.isEmpty()) return;
        Set<Triple> result = new LinkedHashSet<>();
        for (Triple t : triples) {
            String to = null;
            if (t.o().startsWith("<") && (properties.isEmpty() || properties.stream().anyMatch(p -> term(p).equals(t.p())))) {
                to = map.get(t.o().substring(1, t.o().length() - 1));
            }
            result.add(to == null ? t : new Triple(t.s(), t.p(), term(resolve(map, to))));
        }
        triples = result;
    }

    private static String resolve(Map<String, String> map, String iri) {
        String now = iri;
        for (int i = 0; i <= map.size() && map.containsKey(now); i++) now = map.get(now);
        return now;
    }

    /** Puts one element in the place of another: of its own statements only {@code keeps} remain. */
    private void replace(String old, String by, Set<String> keeps) {
        Set<Triple> result = new LinkedHashSet<>();
        for (Triple t : triples) {
            if (t.s().equals(term(old))) {
                if (keeps.stream().noneMatch(p -> term(p).equals(t.p()))) continue;
                result.add(new Triple(term(by), t.p(), t.o().equals(term(old)) ? term(by) : t.o()));
            } else if (t.o().equals(term(old))) {
                if (BEHAVIOR_ENDS.stream().noneMatch(p -> term(p).equals(t.p()))) result.add(new Triple(t.s(), t.p(), term(by)));
            } else {
                result.add(t);
            }
        }
        triples = result;
        names.put(old, by);
    }

    private void remove(String iri) {
        triples.removeIf(t -> t.s().equals(term(iri)) || t.o().equals(term(iri)));
    }

    /** Leaves out layers with everything that only they contain. */
    private static PassDocument withoutLayers(PassDocument document, Set<ModelLayer> left) {
        Set<Triple> triples = read(document);
        Map<String, Set<String>> inside = new HashMap<>();
        for (Triple t : triples) {
            if (t.p().equals(term(StandardPass.contains)) || t.p().equals(term(StandardPass.containsBehavior))
                    || t.p().equals(term(StandardPass.containsBaseBehavior))) {
                inside.computeIfAbsent(t.s(), k -> new LinkedHashSet<>()).add(t.o());
            }
        }
        Set<String> layers = new HashSet<>();
        left.forEach(l -> layers.add(term(l.iri())));
        Set<String> models = new HashSet<>();
        document.processModels().forEach(m -> models.add(term(m.iri())));
        Set<String> kept = new HashSet<>();
        for (PassProcessModel m : document.processModels()) {
            for (ModelLayer l : m.layers()) if (!layers.contains(term(l.iri()))) collect(term(l.iri()), inside, kept);
        }
        Set<String> gone = new HashSet<>();
        layers.forEach(l -> collect(l, inside, gone));
        // The base subject of an extension also has its behavior; what the layer holds itself goes with it.
        Set<String> extensions = new HashSet<>();
        for (PassProcessModel m : document.processModels()) {
            for (Subject s : m.subjects()) {
                if (s.extendedSubject().isPresent() && gone.contains(term(s.iri()))) collect(term(s.iri()), inside, extensions);
            }
        }
        kept.removeAll(extensions);
        gone.removeAll(kept);
        gone.removeAll(models);
        triples.removeIf(t -> gone.contains(t.s()) || gone.contains(t.o()));
        return write(document, triples);
    }

    private static void collect(String start, Map<String, Set<String>> inside, Set<String> result) {
        if (!result.add(start)) return;
        for (String s : inside.getOrDefault(start, Set.of())) collect(s, inside, result);
    }

    // ---------------------------------------------------------------- combining

    private void run() {
        List<Subject> all = new ArrayList<>();
        Map<Subject, Integer> priority = new HashMap<>();
        for (PassProcessModel m : models) {
            for (Subject s : m.subjects()) if (isExtension(s) && !all.contains(s)) all.add(s);
            for (ModelLayer l : m.layers()) {
                for (Subject s : l.subjects()) priority.merge(s, l.priority().orElse(Integer.MAX_VALUE), Math::min);
            }
        }
        // First what others extend; of two for the same subject, the one with the smaller number is more important.
        all.sort(Comparator.comparingInt(Extensions::depth).thenComparing(s -> priority.getOrDefault(s, Integer.MAX_VALUE))
                .thenComparing(PassElement::iri));
        checkNewMessages(all);
        for (Subject s : all) combine(s);
    }

    private static int depth(Subject s) {
        int depth = 0;
        Set<Subject> seen = new HashSet<>();
        for (Subject now = s; now != null && isExtension(now) && seen.add(now); now = now.extendedSubject().orElse(null)) depth++;
        return depth;
    }

    private void combine(Subject extension) {
        String who = "The extension " + Names.quoted(extension);
        String notCombined = who + " could not be combined with the subject it extends: ";
        Subject base = extension.extendedSubject().map(b -> subject(resolve(names, b.iri()))).orElse(null);
        if (base == null || isExtension(base) || models.stream().noneMatch(m -> m.subjects().contains(base))) {
            remark("E1", Remark.Kind.NOT_CHECKED, extension, notCombined + "that one is not available.");
            return;
        }
        List<SubjectBehavior> own = extension.behaviors().stream().filter(b -> !Context.isProvided(b) && !BehaviorCheck.states(b).isEmpty()).toList();
        SubjectBehavior target = SubjectCheck.mainBehavior(base).filter(b -> !own.contains(b)).orElse(null);
        if (target == null && !own.isEmpty()) {
            remark("E1", Remark.Kind.NOT_CHECKED, extension, notCombined + Names.quoted(base) + " has no behavior.");
            return;
        }
        Map<State, String> references = new LinkedHashMap<>();
        for (SubjectBehavior b : own) {
            for (State s : BehaviorCheck.states(b)) {
                if (s.kind() != State.Kind.REFERENCE) continue;
                Optional<String> to = s.referencedState().map(PassElement::iri)
                        .or(() -> s.related(Alps.extends_).stream().map(PassElement::iri).findFirst()).map(iri -> resolve(names, iri));
                if (to.isEmpty() || !(document.element(to.get()).orElse(null) instanceof State)) {
                    remark("E1", Remark.Kind.NOT_CHECKED, extension, notCombined + "the state that " + Names.quoted(s)
                            + " refers to is not available.");
                    return;
                }
                references.put(s, to.get());
            }
        }
        references.forEach((s, to) -> connect(extension, s, (State) document.element(to).orElseThrow()));
        references.forEach((s, to) -> replace(s.iri(), to, REFERENCE_KEEPS));
        own.forEach(b -> {
            replace(b.iri(), target.iri(), Set.of(StandardPass.contains, StandardPass.hasEndState));
        });
        replace(extension.iri(), base.iri(), SUBJECT_KEEPS);
        remark("E1", Remark.Kind.NOTE, extension, who + " was combined with " + Names.quoted(base) + ".");
    }

    private Subject subject(String iri) {
        return document.element(iri).orElse(null) instanceof Subject s ? s : null;
    }

    private void remark(String rule, Remark.Kind kind, PassElement e, String message) {
        remarks.add(new Remark(rule, kind, e, message));
    }

    private List<Exit> exits(State s) {
        return exits.computeIfAbsent(s.iri(), k -> new ArrayList<>(s.outgoingTransitions().stream().map(t -> new Exit(t, null, 0)).toList()));
    }

    /** Rules E2, E3 and E5: what the transitions at a reference do to the state it refers to. */
    private void connect(Subject extension, State reference, State state) {
        List<Transition> added = reference.outgoingTransitions().stream().filter(BehaviorCheck::isFlow).toList();
        String who = "The extension " + Names.quoted(extension);
        if (added.isEmpty()) return;
        if (state.isFinalized()) {
            remark("E5", Remark.Kind.ERROR, reference, who + " changes the exits of " + Names.quoted(state) + ", which is finalized.");
        }
        List<Exit> before = List.copyOf(exits(state));
        if (added.stream().filter(t -> t.kind() == Transition.Kind.SEND).count() > 1 && state.kind() == State.Kind.SEND) {
            remark("E2", Remark.Kind.ERROR, reference, who + " gives the send state " + Names.quoted(state)
                    + " several send transitions, but only one is allowed.");
        }
        int depth = depth(extension);
        for (Transition t : added) {
            Exit old = before.stream().filter(e -> BehaviorCheck.isFlow(e.transition()) && replaces(t, e.transition(), state)
                    && !extension.equals(e.from())).findFirst().orElse(null);
            if (old != null && old.depth() == depth) {
                remark("E3", Remark.Kind.NOTE, t, Names.quoted(t) + " of " + Names.quoted(extension) + " has no effect, because "
                        + Names.quoted(old.from()) + " replaces the same transition and has the higher priority.");
                remove(t.iri());
                continue;
            }
            exits(state).add(new Exit(t, extension, depth));
            if (old == null) continue;
            if (old.transition().alpsType() == AlpsType.FINALIZED) {
                remark("E5", Remark.Kind.ERROR, t, who + " replaces " + Names.quoted(old.transition()) + ", which is a final transition.");
            }
            exits(state).remove(old);
            String gone = old.transition().iri();
            if (sameCondition(t, old.transition())) {
                // It stands for the old one, so it also implements what that one did.
                for (Triple l : List.copyOf(triples)) {
                    if (l.s().equals(term(gone)) && l.p().equals(term(Alps.implements_))) triples.add(new Triple(term(t.iri()), l.p(), l.o()));
                }
                names.put(gone, t.iri());
                triples.removeIf(l -> l.s().equals(term(gone)) || l.o().equals(term(gone)) && !l.p().equals(term(Alps.implements_)));
            } else {
                remove(gone);
            }
        }
    }

    /** A send state has only one send transition, so a new one always replaces it. */
    private boolean replaces(Transition t, Transition old, State state) {
        return t.kind() == Transition.Kind.SEND && old.kind() == Transition.Kind.SEND && state.kind() == State.Kind.SEND
                || sameCondition(t, old);
    }

    private boolean sameCondition(Transition t, Transition old) {
        if (t.kind() != old.kind()) return false;
        return switch (t.kind()) {
            case SEND, RECEIVE -> iri(t.messageType()).equals(iri(old.messageType())) && iri(t.partner()).equals(iri(old.partner()));
            case TIME, USER_CANCEL, SENDING_FAILED -> true;
            default -> t.label().map(String::strip).equals(old.label().map(String::strip));
        };
    }

    private Optional<String> iri(Optional<? extends PassElement> e) {
        return e.map(x -> resolve(names, x.iri()));
    }

    // ---------------------------------------------------------------- messages

    /** Rule E5 for messages: nothing new for finalized subjects and exchanges. */
    private void checkNewMessages(List<Subject> extensions) {
        Map<String, String> bases = new HashMap<>();
        extensions.forEach(e -> e.extendedSubject().ifPresent(b -> bases.put(e.iri(), b.iri())));
        for (PassProcessModel m : models) {
            Set<PassElement> onExtensionLayers = new LinkedHashSet<>();
            Set<PassElement> onOthers = new HashSet<>();
            for (ModelLayer l : m.layers()) {
                boolean extends_ = l.kind() == ModelLayer.Kind.EXTENSION || l.subjects().stream().anyMatch(extensions::contains);
                (extends_ ? onExtensionLayers : onOthers).addAll(l.related(StandardPass.contains));
            }
            List<MessageExchange> all = m.elements(MessageExchange.class);
            List<MessageExchange> added = all.stream().filter(e -> e.sender().filter(extensions::contains).isPresent()
                    || e.receiver().filter(extensions::contains).isPresent()
                    || onExtensionLayers.contains(e) && !onOthers.contains(e)).toList();
            for (MessageExchange e : added) {
                Subject from = end(e.sender(), bases);
                Subject to = end(e.receiver(), bases);
                if (from == null || to == null) continue;
                List<MessageExchange> old = all.stream().filter(o -> !added.contains(o) && o.sender().filter(from::equals).isPresent()
                        && o.receiver().filter(to::equals).isPresent()).toList();
                if (old.stream().anyMatch(o -> o.messageType().equals(e.messageType()))) continue;
                PassElement closed = from.isFinalized() ? from : to.isFinalized() ? to
                        : old.stream().filter(o -> o.hasType(Alps.FinalizedMessageExchange)).findFirst().orElse(null);
                if (closed == null) continue;
                remark("E5", Remark.Kind.ERROR, e, "An extension layer adds the message " + e.messageType().map(Names::quoted).orElse("without a name")
                        + " from " + Names.quoted(from) + " to " + Names.quoted(to) + ", but " + Names.quoted(closed) + " is finalized.");
            }
        }
    }

    private Subject end(Optional<Subject> s, Map<String, String> bases) {
        return s.map(e -> subject(resolve(bases, e.iri()))).orElse(null);
    }
}
