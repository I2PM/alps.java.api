package net.i2pm.alps.verification;

import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.vocab.Alps;
import net.i2pm.alps.vocab.StandardPass;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/** The subject level: which subject implements which, and the messages between them (rules M2, M6, S1 to S8). */
final class SubjectCheck {

    /** A communication channel or restriction between two subjects. */
    private record Pair(PassElement element, String one, String other) {
        boolean connects(String a, String b) {
            return one.equals(a) && other.equals(b) || one.equals(b) && other.equals(a);
        }
    }

    private final Context context;
    private final Map<String, Subject> xSubjects = new LinkedHashMap<>();
    private final List<Subject> ySubjects = new ArrayList<>();
    /** IRI of a subject of X to the subjects of Y that implement it. */
    private final Map<String, List<Subject>> implementers = new LinkedHashMap<>();
    /** IRI of a subject of Y to the subjects of X it implements. */
    private final Map<String, List<Subject>> implemented = new LinkedHashMap<>();
    private Groups groups;
    /** IRIs of the subjects of X that several subjects of Y share (rule S10). */
    private final Set<String> split = new LinkedHashSet<>();
    private List<Exchange> xExchanges;
    private List<Exchange> yExchanges;
    private List<Pair> restrictions;
    private List<Pair> channels;

    SubjectCheck(Context context) {
        this.context = context;
    }

    void run() {
        context.checkSupport(context.x);
        context.checkSupport(context.y);
        context.checkLinks();
        context.checkCalls();
        context.checkProvidedLinks();
        checkPriorities(context.x, true);
        checkPriorities(context.y, false);
        checkDeactivated(context.x, true);
        checkDeactivated(context.y, false);
        context.messages.checkParents();
        subjects(context.x).stream().filter(s -> isSupported(s, true)).forEach(s -> xSubjects.put(s.iri(), s));
        subjects(context.y).stream().filter(s -> isSupported(s, false)).forEach(ySubjects::add);
        for (Subject x : xSubjects.values()) implementers.put(x.iri(), new ArrayList<>());
        for (Subject y : ySubjects) {
            List<Subject> targets = Context.implemented(y).stream().map(xSubjects::get).filter(s -> s != null).toList();
            implemented.put(y.iri(), targets);
            targets.forEach(x -> implementers.get(x.iri()).add(y));
        }
        xExchanges = complete(Exchange.of(context.x), true);
        yExchanges = Groups.expand(complete(Exchange.of(context.y), false));
        xSubjects.values().stream().filter(this::isSplit).forEach(x -> split.add(x.iri()));
        groups = new Groups(xSubjects.values(), ySubjects, implementers, implemented, split);
        restrictions = pairs(Alps.CommunicationRestriction);
        channels = pairs(Alps.CommunicationChannel);

        checkSpecification();
        if (implementers.values().stream().allMatch(List::isEmpty)) {
            if (context.x.subjects().isEmpty()) {
                context.notSupported(true, context.x, "The specification " + Names.quoted(context.x) + " has no subjects.");
            } else if (!xSubjects.isEmpty()) {
                context.error("M1", context.x, context.y, "No subject of " + Names.quoted(context.y)
                        + " implements a subject of " + Names.quoted(context.x) + ".");
            }
            return;
        }
        for (Subject x : xSubjects.values()) checkSubject(x);
        for (Subject y : ySubjects) checkMerging(y);
        for (Exchange e : xExchanges) checkRequired(e);
        checkAdditionalMessages();
        checkRestrictions();
        checkChannels();
        checkBehaviors();
    }

    /** The subjects of a model, also those that are only listed in a group. */
    private static Set<Subject> subjects(PassProcessModel model) {
        Set<Subject> result = new LinkedHashSet<>(model.subjects());
        for (Subject s : List.copyOf(result)) result.addAll(Groups.content(s));
        return result;
    }

    private boolean isSupported(Subject s, boolean spec) {
        if (isProvider(s)) {
            boolean guard = s.behaviors().isEmpty() || s.behaviors().stream().anyMatch(Guard::isGuard);
            if (guard && s.extendedSubject().filter(e -> !isProvider(e)).isEmpty()) {
                context.notSupported(spec, s, "The guard extension " + Names.quoted(s)
                        + (s.extendedSubject().isEmpty() ? " extends no available subject." : " extends another extension, which is not supported yet."));
            }
            return false; // what counts is who calls the macro or is guarded
        }
        if (s.kind() != Subject.Kind.EXTENSION) {
            if (s.hasType(Alps.SystemInterfaceSubject)) {
                s.members().stream().filter(m -> m.kind() != Subject.Kind.INTERFACE).findFirst().ifPresent(m ->
                        context.add("S9", spec ? Severity.SPECIFICATION_ERROR : Severity.ERROR, spec ? s : null, spec ? null : s, "The system interface " + Names.quoted(s)
                                + " contains " + Names.quoted(m) + ", which is not an interface subject. Only a subject group may contain it."));
            }
            return true;
        }
        return false; // could not be combined with its subject, which is reported (E1)
    }

    /** Whether a subject only provides a macro or guard. Visio writes such extensions as plain extensions. */
    static boolean isProvider(Subject s) {
        return s.kind() == Subject.Kind.MACRO_EXTENSION || s.kind() == Subject.Kind.STAND_ALONE_MACRO
                || s.kind() == Subject.Kind.GUARD_EXTENSION
                || s.kind() == Subject.Kind.EXTENSION && !s.behaviors().isEmpty() && s.behaviors().stream().allMatch(Context::isProvided);
    }

    /** The subject an exchange belongs to: for a macro or guard extension the one it extends. */
    private static PassElement owner(PassElement e) {
        return e instanceof Subject s && isProvider(s) && s.extendedSubject().isPresent()
                ? s.extendedSubject().get() : e;
    }

    private List<Exchange> complete(List<Exchange> all, boolean spec) {
        for (Exchange e : all) {
            if (!e.isComplete()) {
                context.notSupported(spec, e.element(), "The message exchange " + Names.quoted(e.element())
                        + " has no sender or no receiver.");
            }
        }
        return all.stream().filter(Exchange::isComplete)
                .map(e -> new Exchange(e.element(), e.type(), owner(e.sender()), owner(e.receiver()), e.message())).toList();
    }

    private List<Pair> pairs(String type) {
        List<Pair> result = new ArrayList<>();
        for (PassElement e : context.x.elements(PassElement.class)) {
            if (!e.hasType(type)) continue;
            Set<String> ends = new LinkedHashSet<>();
            for (String p : List.of(StandardPass.hasCorrespondent, StandardPass.hasSender, StandardPass.hasReceiver)) {
                e.related(p).forEach(s -> ends.add(s.iri()));
            }
            if (ends.size() == 2) {
                var it = ends.iterator();
                result.add(new Pair(e, it.next(), it.next()));
            } else {
                context.notSupported(true, e, Names.quoted(e) + " does not connect exactly two subjects.");
            }
        }
        return result;
    }

    private void checkSpecification() {
        for (Pair r : restrictions) {
            boolean channel = channels.stream().anyMatch(c -> c.connects(r.one(), r.other()));
            if (channel || Groups.expand(xExchanges).stream().anyMatch(e -> e.connects(r.one(), r.other()))) {
                context.add("S6", Severity.SPECIFICATION_ERROR, r.element(), null, "The communication restriction "
                        + Names.quoted(r.element()) + " forbids what a " + (channel ? "communication channel" : "message exchange")
                        + " between the same subjects describes.");
            }
        }
    }

    // ---------------------------------------------------------------- subjects

    /**
     * Whether several subjects of Y share a subject of X (rule S10). An interface subject may always be shared. An
     * abstract one with a behavior is shared if its implementers do not all implement the same states of it; otherwise
     * each of them is a complete implementation of its own.
     */
    private boolean isSplit(Subject x) {
        if (x.kind() == Subject.Kind.INTERFACE) return true;
        List<Subject> ys = implementers.get(x.iri());
        if (x.isAbstract() && ys.stream().anyMatch(y -> !Groups.content(y).isEmpty())) return true;
        if (!x.isAbstract() || ys.size() < 2) return false;
        Set<String> all = new LinkedHashSet<>();
        mainBehavior(x).ifPresent(b -> BehaviorCheck.states(b).forEach(s -> all.add(s.iri())));
        if (all.isEmpty()) return true;
        Set<Set<String>> parts = new LinkedHashSet<>();
        for (Subject y : ys) {
            if (!isDescribed(y)) continue;
            Set<String> part = new LinkedHashSet<>();
            mainBehavior(y).ifPresent(b -> BehaviorCheck.states(b).forEach(s -> part.addAll(Context.implemented(s))));
            part.retainAll(all);
            parts.add(part);
        }
        boolean othersElsewhere = ys.stream().anyMatch(y -> !isDescribed(y));
        return parts.size() > 1 || parts.size() == 1 && othersElsewhere && !parts.contains(all);
    }

    /** Rule S10: a normal subject must not be split up over the subjects of a group. */
    private void checkSplitting(Subject x, Subject group) {
        long inside = Groups.content(group).stream().filter(s -> !Groups.isGroup(s)).count();
        if (x.kind() == Subject.Kind.INTERFACE || x.isAbstract() || inside < 2) return;
        context.error("S10", x, group, "The group " + Names.quoted(group) + " with " + inside + " subjects implements "
                + Names.quoted(x) + ". Only interface and abstract subjects may be split up.");
    }

    /** Whether Y describes what this subject does; an interface subject says it does not (M6). */
    private static boolean isDescribed(Subject y) {
        return y.kind() != Subject.Kind.INTERFACE && !Groups.isGroup(y);
    }

    private List<Subject> described(PassElement x) {
        return groups.implementers(x).stream().filter(SubjectCheck::isDescribed).toList();
    }

    private static boolean isMulti(Subject s) {
        return s.isMultiSubject() || s.maximumInstances().orElse(0) > 1;
    }

    private static boolean isSingle(Subject s) {
        return !isMulti(s) && (s.hasType(StandardPass.SingleSubject) || s.maximumInstances().orElse(0) == 1);
    }

    private void checkSubject(Subject x) {
        List<Subject> ys = implementers.get(x.iri());
        Set<Subject> content = Groups.content(x);
        if (groups.implementers(x).isEmpty()) {
            Optional<Exchange> needed = xExchanges.stream().filter(e ->
                    e.sender().iri().equals(x.iri()) && !described(e.receiver()).isEmpty()
                            || e.receiver().iri().equals(x.iri()) && !described(e.sender()).isEmpty()).findFirst();
            if (needed.isPresent()) {
                context.error("M6", x, null, "No subject implements " + Names.quoted(x) + ", although it exchanges "
                        + needed.get().messageName() + " with a subject whose behavior is described.");
            } else if (content.isEmpty()) {
                context.add("M6", Severity.NOTE, x, null, "The subject " + Names.quoted(x) + " is not covered.");
            }
            return;
        }
        if (Groups.isGroup(x)) {
            if (x.isFinalized() && !content.isEmpty()) checkContent(x, content, ys);
            return;
        }
        for (Subject y : ys) {
            if (Groups.isGroup(y)) {
                checkSplitting(x, y);
                continue;
            }
            boolean described = isDescribed(y);
            if (x.kind() == Subject.Kind.FULLY_SPECIFIED && !x.isAbstract() && described && y.isAbstract()) {
                context.error("S1", x, y, "The abstract subject " + Names.quoted(y) + " cannot implement the fully specified subject "
                        + Names.quoted(x) + ".");
            }
            if (isSingle(x) && isMulti(y)) {
                context.error("S1", x, y, Names.quoted(y) + " may have several instances, but " + Names.quoted(x)
                        + " is a single subject.");
            }
            if (isMulti(x) && !isMulti(y) && implemented.get(y.iri()).stream().noneMatch(SubjectCheck::isSingle)) {
                context.error("S1", x, y, Names.quoted(y) + " is not a multi-subject, but " + Names.quoted(x) + " is one.");
            }
            if (isMulti(x) && isMulti(y) && x.maximumInstances().isPresent()
                    && (y.maximumInstances().isEmpty() || y.maximumInstances().getAsInt() > x.maximumInstances().getAsInt())) {
                context.add("S1", Severity.WARNING, x, y, Names.quoted(y) + " may have more instances than " + Names.quoted(x)
                        + " (at most " + x.maximumInstances().getAsInt() + ").");
            }
            if (x.isStartSubject() && described) {
                // If the subject is split up, one part that can start is enough.
                boolean anotherStarts = split.contains(x.iri()) && ys.stream().anyMatch(other -> beginsWithReceive(other).isEmpty());
                if (!anotherStarts) {
                    beginsWithReceive(y).ifPresent(s -> context.error("S1", x, y, "The start subject " + Names.quoted(y)
                            + " begins with the receive state " + Names.quoted(s) + "."));
                }
            }
        }
    }

    private static Optional<State> beginsWithReceive(Subject y) {
        return mainBehavior(y).flatMap(SubjectBehavior::initialState).filter(s -> s.kind() == State.Kind.RECEIVE);
    }

    /** Rule S9: a finalized group gets no additional subjects. */
    private void checkContent(Subject x, Set<Subject> content, List<Subject> ys) {
        Set<Subject> inside = new LinkedHashSet<>(ys);
        ys.forEach(y -> inside.addAll(Groups.content(y)));
        for (Subject y : inside) {
            if (Groups.isGroup(y) || implemented.getOrDefault(y.iri(), List.of()).stream().anyMatch(content::contains)) continue;
            context.error("S9", x, y, "The group " + Names.quoted(x) + " is finalized, but " + Names.quoted(y)
                    + " is an additional subject in it.");
        }
    }

    private void checkMerging(Subject y) {
        List<Subject> all = implemented.get(y.iri());
        // A group together with a subject in it is no merging.
        List<Subject> xs = all.stream().filter(x -> Groups.content(x).stream().noneMatch(all::contains)).toList();
        if (xs.size() < 2) return;
        String start = Names.quoted(y) + " implements several subjects, but ";
        for (Subject x : xs) {
            if (x.isFinalized()) {
                context.error("S5", x, y, start + Names.quoted(x) + " is finalized.");
            } else if (!x.isAbstract() && x.kind() != Subject.Kind.INTERFACE) {
                context.error("S7", x, y, start + Names.quoted(x) + " is neither abstract nor an interface subject.");
            }
        }
        for (int i = 0; i < xs.size(); i++) {
            for (int j = i + 1; j < xs.size(); j++) {
                Subject a = xs.get(i);
                Subject b = xs.get(j);
                String both = Names.quoted(a) + " and " + Names.quoted(b);
                for (Exchange e : xExchanges) {
                    if (e.type() != Exchange.Type.ABSTRACT && e.connects(a.iri(), b.iri())) {
                        context.error("S7", e.element(), y, start + "the exchange of " + e.messageName() + " between " + both
                                + " is not abstract, so they must stay separate.");
                    }
                }
                for (Pair r : restrictions) {
                    if (isIn(a, r.one()) && isIn(b, r.other()) || isIn(b, r.one()) && isIn(a, r.other())) {
                        context.error("S7", r.element(), y, start + "a communication restriction keeps " + both + " apart.");
                    }
                }
            }
        }
    }

    /** Whether a subject of X is the given one or inside it. */
    private boolean isIn(Subject x, String iri) {
        return x.iri().equals(iri) || xSubjects.containsKey(iri) && Groups.content(xSubjects.get(iri)).contains(x);
    }

    // ---------------------------------------------------------------- messages

    /** Rules S2 to S4: the exchange must exist, for every described subject that takes part in it. */
    private void checkRequired(Exchange x) {
        Set<Subject> senders = groups.implementers(x.sender());
        Set<Subject> receivers = groups.implementers(x.receiver());
        if (senders.isEmpty() || receivers.isEmpty()) return; // reported with the subject
        if (senders.stream().noneMatch(SubjectCheck::isDescribed) && receivers.stream().noneMatch(SubjectCheck::isDescribed)) {
            if (yExchanges.stream().noneMatch(e -> matches(e, x, senders, receivers) == Messages.Match.YES)) {
                context.add("M6", Severity.NOTE, x.element(), null, "The exchange of " + x.messageName() + " from "
                        + Names.quoted(x.sender()) + " to " + Names.quoted(x.receiver()) + " is not covered.");
            }
            return;
        }
        groups.units(x.sender()).forEach(unit -> checkRequired(x, unit, true, senders, receivers));
        groups.units(x.receiver()).forEach(unit -> checkRequired(x, unit, false, senders, receivers));
    }

    /** One of the subjects in {@code unit} must take part in the exchange. */
    private void checkRequired(Exchange x, Set<Subject> unit, boolean sends, Set<Subject> senders, Set<Subject> receivers) {
        List<Subject> described = unit.stream().filter(SubjectCheck::isDescribed).toList();
        if (described.isEmpty()) return;
        // Merged: nothing to send if the exchange is abstract; otherwise checkMerging reports it. With a group on the other
        // side, the rest of the group still has to take part.
        if (unit.stream().anyMatch(y -> (sends ? receivers : senders).contains(y) && (x.type() == Exchange.Type.ABSTRACT
                || contains(implemented.get(y.iri()), x.sender()) && contains(implemented.get(y.iri()), x.receiver())))) return;
        Messages.Match best = Messages.Match.NO;
        for (Exchange e : yExchanges) {
            if (!contains(unit, sends ? e.sender() : e.receiver())) continue;
            Messages.Match m = matches(e, x, senders, receivers);
            if (m == Messages.Match.YES || best == Messages.Match.NO) best = m;
        }
        if (best == Messages.Match.YES) return;
        String rule = switch (x.type()) {
            case STANDARD -> "S2";
            case ABSTRACT -> "S3";
            case FINALIZED -> "S4";
        };
        String who = described.size() == 1 ? Names.quoted(described.getFirst()) + " does not "
                : "None of " + String.join(", ", described.stream().map(Names::quoted).toList()) + " can ";
        String message = who + (sends ? "send " : "receive ") + x.messageName()
                + (sends ? " to the subject that implements " + Names.quoted(x.receiver())
                : " from the subject that implements " + Names.quoted(x.sender())) + ".";
        missing(rule, x.element(), described.getFirst(), message, best);
    }

    /** Reports a missing message; in open world mode not as an error if a message with an unknown parent may be it. */
    private void missing(String rule, PassElement x, PassElement y, String message, Messages.Match match) {
        if (match == Messages.Match.UNKNOWN && context.mode == Mode.OPEN_WORLD) {
            context.add(rule, Severity.NOT_CHECKED, x, y, message
                    + " A message whose parent is in neither model may stand for it.");
        } else {
            context.error(rule, x, y, message);
        }
    }

    private Messages.Match matches(Exchange y, Exchange x, Set<Subject> senders, Set<Subject> receivers) {
        if (!contains(senders, y.sender()) || !contains(receivers, y.receiver())) return Messages.Match.NO;
        return context.messages.match(y.message(), x.message());
    }

    private static boolean contains(Collection<Subject> subjects, PassElement e) {
        return subjects.stream().anyMatch(s -> s.iri().equals(e.iri()));
    }

    /** Rules S4 and S5: no additional messages for finalized exchanges and finalized subjects. */
    private void checkAdditionalMessages() {
        for (Exchange y : yExchanges) {
            List<Subject> from = groups.covered(y.sender());
            List<Subject> to = groups.covered(y.receiver());
            Exchange closed = xExchanges.stream().filter(x -> x.type() == Exchange.Type.FINALIZED
                    && contains(from, x.sender()) && contains(to, x.receiver())).findFirst().orElse(null);
            Subject finalized = java.util.stream.Stream.concat(from.stream(), to.stream()).filter(Subject::isFinalized)
                    .filter(s -> Groups.content(s).isEmpty() && !(from.contains(s) && to.contains(s))).findFirst().orElse(null);
            if (closed == null && finalized == null) continue;
            Messages.Match best = Messages.Match.NO;
            for (Exchange x : xExchanges) {
                if (!contains(from, x.sender()) || !contains(to, x.receiver())) continue;
                Messages.Match m = context.messages.match(y.message(), x.message());
                if (m == Messages.Match.YES || best == Messages.Match.NO) best = m;
            }
            if (best == Messages.Match.YES) continue;
            String message = "The message " + y.messageName() + " from " + Names.quoted(y.sender()) + " to "
                    + Names.quoted(y.receiver()) + " is additional, but "
                    + (closed != null ? "the exchange " + Names.quoted(closed.element()) : Names.quoted(finalized)) + " is finalized.";
            missing(closed != null ? "S4" : "S5", closed != null ? closed.element() : finalized, y.element(), message, best);
        }
    }

    private void checkRestrictions() {
        for (Pair r : restrictions) {
            for (Exchange e : yExchanges) {
                if (implementsBoth(e, r)) {
                    context.error("S6", r.element(), e.element(), "A communication restriction forbids the message " + e.messageName()
                            + " from " + Names.quoted(e.sender()) + " to " + Names.quoted(e.receiver()) + ".");
                }
            }
        }
    }

    private void checkChannels() {
        for (Pair c : channels) {
            if (!xSubjects.containsKey(c.one()) || !xSubjects.containsKey(c.other())) continue;
            Set<Subject> ones = groups.implementers(xSubjects.get(c.one()));
            Set<Subject> others = groups.implementers(xSubjects.get(c.other()));
            if (ones.isEmpty() || others.isEmpty() || ones.stream().anyMatch(others::contains)) continue;
            if (yExchanges.stream().noneMatch(e -> implementsBoth(e, c))) {
                context.add("S8", Severity.NOTE, c.element(), null, "The communication channel " + Names.quoted(c.element())
                        + " is not used.");
            }
        }
    }

    private boolean implementsBoth(Exchange e, Pair p) {
        for (Subject a : groups.covered(e.sender())) {
            for (Subject b : groups.covered(e.receiver())) {
                if (p.connects(a.iri(), b.iri())) return true;
            }
        }
        return false;
    }

    // ---------------------------------------------------------------- behaviors

    private void checkBehaviors() {
        Map<String, List<Subject>> partners = groups.partners(xSubjects.values());
        List<Exchange> exchanges = Groups.expand(xExchanges);
        for (Subject y : ySubjects) {
            Set<String> owned = new LinkedHashSet<>();
            groups.covered(y).forEach(x -> x.behaviors().forEach(b -> owned.add(b.iri())));
            y.behaviors().stream().filter(b -> !Context.isProvided(b)).forEach(b -> checkStateLinks(b, owned));
        }
        Set<SubjectBehavior> called = new LinkedHashSet<>();
        xSubjects.values().forEach(x -> {
            called.addAll(withMacros(x.behaviors()));
            called.addAll(withMacros(Guard.all(x, context.x)));
        });
        for (SubjectBehavior b : context.x.elements(SubjectBehavior.class)) {
            if (b.kind() == SubjectBehavior.Kind.MACRO && !called.contains(b)) {
                context.add("B18", Severity.NOTE, b, null, "The macro " + Names.quoted(b) + " is never called, so nothing follows from it.");
            }
        }
        AdditionalGuards.checkPlaces(context, xSubjects.keySet(), xSubjects.values().stream().map(SubjectCheck::mainBehavior)
                .flatMap(Optional::stream).collect(java.util.stream.Collectors.toSet()));
        for (Subject x : xSubjects.values()) {
            for (SubjectBehavior b : x.behaviors()) reportOther(b, x, true);
            for (Subject y : implementers.get(x.iri())) {
                Optional<SubjectBehavior> xb = mainBehavior(x).filter(b -> !BehaviorCheck.states(b).isEmpty());
                if (xb.isEmpty()) {
                    AdditionalGuards.checkWithoutBehavior(context, x, y);
                    for (Subject inner : Groups.content(y)) AdditionalGuards.checkWithoutBehavior(context, x, inner);
                    if (!Guard.of(x, context.x).isEmpty()) {
                        context.notSupported(true, x, Names.quoted(x) + " has a guard, but no behavior that it could guard.");
                    }
                    continue;
                }
                if (split.contains(x.iri()) && (implementers.get(x.iri()).size() > 1 || !Groups.content(y).isEmpty())) {
                    if (y.equals(implementers.get(x.iri()).getFirst())) checkTogether(x, xb.get(), partners, exchanges);
                    continue;
                }
                if (!Groups.content(y).isEmpty()) {
                    if (Groups.content(y).size() < 2) context.notSupported(false, y, "The behavior of " + Names.quoted(x)
                            + " was not compared, because the group " + Names.quoted(y) + " implements it, not the subject inside.");
                    continue; // otherwise reported by checkSplitting
                }
                if (!isDescribed(y)) {
                    context.add("M6", Severity.NOTE, x, y, "The behavior of " + Names.quoted(x) + " is not covered, because "
                            + Names.quoted(y) + " is an interface subject.");
                    continue;
                }
                for (SubjectBehavior b : y.behaviors()) reportOther(b, y, false);
                Optional<SubjectBehavior> yb = mainBehavior(y).filter(b -> !BehaviorCheck.states(b).isEmpty());
                if (yb.isEmpty()) {
                    context.error("M2", x, y, Names.quoted(y) + " has no behavior, but " + Names.quoted(x) + " has one.");
                    continue;
                }
                new BehaviorCheck(context, partners, exchanges, x, y, xb.get(), yb.get()).run();
            }
        }
    }

    /** Rule S11: several subjects of Y share the behavior of an abstract subject. */
    private void checkTogether(Subject x, SubjectBehavior xb, Map<String, List<Subject>> partners, List<Exchange> exchanges) {
        List<Subject> parts = groups.implementers(x).stream().filter(y -> Groups.content(y).isEmpty()).toList();
        String who = String.join(", ", parts.stream().map(Names::quoted).toList());
        if (parts.size() > 1 && !Guard.of(x, context.x).isEmpty()) {
            context.error("S10", x, parts.getFirst(), Names.quoted(x) + " has a guard, so it must not be split up over " + who + ".");
            return;
        }
        if (parts.stream().noneMatch(SubjectCheck::isDescribed)) {
            context.add("M6", Severity.NOTE, x, parts.getFirst(), "The behavior of " + Names.quoted(x) + " is not covered, because "
                    + who + " are interface subjects.");
            return;
        }
        for (Subject y : parts) {
            for (SubjectBehavior b : y.behaviors()) reportOther(b, y, false);
            if (!isDescribed(y) || mainBehavior(y).filter(b -> !BehaviorCheck.states(b).isEmpty()).isEmpty()) {
                context.notSupported(false, y, "The behavior of " + Names.quoted(x) + " is split up over " + who + ", but "
                        + Names.quoted(y) + " has no behavior here. So it was not checked.");
                return;
            }
        }
        new BehaviorCheck(context, partners, exchanges, x, parts, xb, parts.stream().map(y -> mainBehavior(y).orElseThrow()).toList())
                .runTogether(yExchanges);
    }

    /** The behaviors and all macros they call, directly or through other macros. */
    private static Set<SubjectBehavior> withMacros(List<SubjectBehavior> behaviors) {
        Set<SubjectBehavior> result = new LinkedHashSet<>();
        // A macro counts only if it is called.
        List<SubjectBehavior> todo = new ArrayList<>(behaviors.stream()
                .filter(b -> b.kind() != SubjectBehavior.Kind.MACRO).toList());
        while (!todo.isEmpty()) {
            SubjectBehavior b = todo.removeFirst();
            if (result.add(b)) BehaviorCheck.states(b).forEach(state -> state.macroBehavior().ifPresent(todo::add));
        }
        return result;
    }

    /** A state may only implement states of the subjects its own subject implements. */
    private void checkStateLinks(SubjectBehavior behavior, Set<String> owned) {
        for (State s : BehaviorCheck.states(behavior)) {
            for (String iri : Context.implemented(s)) {
                if (!(context.inX(iri).orElse(null) instanceof State target)) continue;
                Optional<SubjectBehavior> home = target.behavior();
                if (home.isPresent() && !Context.isProvided(home.get()) && !owned.contains(home.get().iri())) {
                    context.error("M5", target, s, "The state " + Names.quoted(s) + " implements " + Names.quoted(target)
                            + ", but its subject does not implement the subject that one belongs to.");
                }
            }
        }
    }

    private void reportOther(SubjectBehavior b, Subject s, boolean spec) {
        switch (b.kind()) {
            case EXTENSION -> context.notSupported(spec, b, "The " + b.kind().name().toLowerCase()
                    + " behavior " + Names.quoted(b) + " of " + Names.quoted(s) + " is not supported yet.");
            default -> { }
        }
    }

    /** Rule B27: reports guards that never become active because of their priority. */
    private void checkDeactivated(PassProcessModel model, boolean spec) {
        for (Subject s : model.subjects()) {
            if (s.extendedSubject().isPresent()) continue;
            for (SubjectBehavior b : Guard.all(s, model)) {
                switch (Guard.status(b, s, model)) {
                    case DEACTIVATED -> context.add("B27", Severity.WARNING, spec ? b : null, spec ? null : b, "The guard " + Names.quoted(b)
                            + " is deactivated, because its layer has a lower priority (a greater number) than the normal behavior of "
                            + Names.quoted(s) + ". " + (spec ? "So nothing follows from it." : "So it was ignored."));
                    case UNCLEAR -> context.notSupported(spec, b, "Whether the guard " + Names.quoted(b) + " can interrupt the normal behavior of "
                            + Names.quoted(s) + " everywhere is not clear, because its layer does not have a higher priority than all layers of that behavior.");
                    default -> { }
                }
            }
        }
    }

    /** Two layers with the same priority: which one comes first is not clear (B24). */
    private void checkPriorities(PassProcessModel model, boolean spec) {
        Map<Integer, List<ModelLayer>> layers = new java.util.TreeMap<>();
        for (ModelLayer l : model.layers()) l.priority().ifPresent(p -> layers.computeIfAbsent(p, k -> new ArrayList<>()).add(l));
        layers.forEach((p, same) -> {
            if (same.size() < 2) return;
            context.add("B24", Severity.WARNING, spec ? same.getFirst() : null, spec ? null : same.getFirst(), "The layers "
                    + String.join(", ", same.stream().map(Names::quoted).toList()) + " have the same priority number " + p
                    + ". Every layer of a model should have its own.");
        });
    }

    static Optional<SubjectBehavior> mainBehavior(Subject s) {
        return s.baseBehavior().or(() -> s.behaviors().stream()
                .filter(b -> b.kind() == SubjectBehavior.Kind.BASE || b.kind() == SubjectBehavior.Kind.OTHER).findFirst());
    }
}
