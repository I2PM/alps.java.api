package net.i2pm.alps.verification;

import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.vocab.Alps;
import net.i2pm.alps.vocab.StandardPass;

import java.lang.reflect.Field;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

/** The two models, the links between them and the findings so far. X is the specification, Y the implementing model. */
final class Context {

    private static final Set<String> KNOWN_TYPES = knownTypes();

    final PassProcessModel x;
    final PassProcessModel y;
    final Mode mode;
    /** Further specifications that are checked too, each on its own (C1). */
    final List<PassProcessModel> others;
    final Messages messages;
    private final Map<String, PassElement> xElements = new LinkedHashMap<>();
    private final List<Finding> findings = new ArrayList<>();
    private final Set<List<Object>> reported = new HashSet<>();
    /** Pairs of behaviors already compared, so that a macro called twice is compared once. */
    final Set<List<String>> compared = new HashSet<>();
    /** What {@link #implementedProvided} has found. */
    private final Map<String, Set<String>> provided = new HashMap<>();

    Context(PassProcessModel x, PassProcessModel y, Mode mode, List<PassProcessModel> others) {
        this.others = others;
        this.x = x;
        this.y = y;
        this.mode = mode;
        xElements.put(x.iri(), x);
        x.elements(PassElement.class).forEach(e -> xElements.put(e.iri(), e));
        this.messages = new Messages(this);
    }

    // ---------------------------------------------------------------- findings

    void add(String rule, Severity severity, PassElement inX, PassElement inY, String message, List<String> path) {
        // Comparing a macro for several callers shows the same problem again.
        if (!reported.add(List.of(rule, severity, inX == null ? "" : inX.iri(), inY == null ? "" : inY.iri(), message))) return;
        findings.add(new Finding(rule, severity, Optional.ofNullable(inX).map(Finding.Element::of),
                Optional.ofNullable(inY).map(Finding.Element::of), message, path));
    }

    void add(String rule, Severity severity, PassElement inX, PassElement inY, String message) {
        add(rule, severity, inX, inY, message, List.of());
    }

    void error(String rule, PassElement inX, PassElement inY, String message) {
        add(rule, Severity.ERROR, inX, inY, message);
    }

    void add(Extensions.Remark r, boolean spec) {
        switch (r.kind()) {
            case ERROR -> add(r.rule(), spec ? Severity.SPECIFICATION_ERROR : Severity.ERROR, spec ? r.element() : null,
                    spec ? null : r.element(), r.message());
            case NOT_CHECKED -> notSupported(spec, r.element(), r.message());
            case NOTE -> add(r.rule(), Severity.NOTE, spec ? r.element() : null, spec ? null : r.element(), r.message());
        }
    }

    List<Finding> findings() {
        return List.copyOf(findings);
    }

    // ---------------------------------------------------------------- links

    /**
     * The IRIs an element implements. Not {@link Subject#implementedSubjects()}: that leaves out targets that are not
     * in the same document.
     */
    static Set<String> implemented(PassElement e) {
        Set<String> result = new LinkedHashSet<>();
        e.related(Alps.implements_).forEach(t -> result.add(t.iri()));
        return result;
    }

    Optional<PassElement> inX(String iri) {
        return Optional.ofNullable(xElements.get(iri));
    }

    /** Rule M5 for all links of Y. */
    void checkLinks() {
        String own = Names.namespace(x.iri());
        Map<String, List<PassElement>> foreign = new TreeMap<>();
        List<PassElement> all = new ArrayList<>(y.elements(PassElement.class));
        all.add(y);
        for (PassElement e : all) {
            for (String iri : implemented(e)) {
                PassElement target = xElements.get(iri);
                if (target != null) {
                    if (!sort(e).equals(sort(target))) {
                        error("M5", target, e, Names.quoted(e) + " (" + sort(e) + ") cannot implement "
                                + Names.quoted(target) + " (" + sort(target) + ").");
                    }
                } else if (Names.namespace(iri).equals(own)) {
                    unknown("M5", e, Names.quoted(e) + " implements <" + iri + ">, which does not exist in the specification.");
                } else {
                    foreign.computeIfAbsent(Names.namespace(iri), k -> new ArrayList<>()).add(e);
                }
            }
        }
        others.forEach(o -> foreign.remove(Names.namespace(o.iri())));
        foreign.forEach((namespace, elements) -> unknown("M5", elements.getFirst(), elements.size()
                + " link(s) point to elements of <" + namespace + ">, which is not available, for example from "
                + Names.quoted(elements.getFirst()) + ". They cannot be checked."));
    }

    /** Rule C1: what X itself implements must be checked as well. */
    void checkOwnSpecifications() {
        Set<String> missing = new java.util.TreeSet<>();
        for (PassElement e : x.elements(PassElement.class)) {
            for (String iri : implemented(e)) missing.add(Names.namespace(iri));
        }
        implemented(x).forEach(iri -> missing.add(Names.namespace(iri)));
        missing.remove(Names.namespace(x.iri()));
        missing.remove(Names.namespace(y.iri()));
        others.forEach(o -> missing.remove(Names.namespace(o.iri())));
        for (String namespace : missing) {
            add("C1", mode == Mode.STRICT ? Severity.NOT_CHECKED : Severity.WARNING, x, null, Names.quoted(x) + " implements a specification itself, <"
                    + namespace + ">. Its rules stay in force, but it was not given, so they were not checked.");
        }
    }

    private void unknown(String rule, PassElement inY, String message) {
        add(rule, mode == Mode.STRICT ? Severity.ERROR : Severity.WARNING, null, inY, message);
    }

    private static String sort(PassElement e) {
        if (e instanceof Subject) return "subject";
        if (e instanceof State) return "state";
        if (e instanceof Transition) return "transition";
        if (e instanceof SubjectBehavior) return "behavior";
        if (e instanceof MessageSpecification) return "message";
        if (e instanceof ModelLayer || e instanceof PassProcessModel) return "model or layer";
        return "other element";
    }

    // ---------------------------------------------------------------- what is not supported

    /** Reports types the ontology does not know. */
    void checkSupport(PassProcessModel model) {
        boolean spec = model.equals(x);
        for (PassElement e : model.elements(PassElement.class)) {
            if (Exchange.legacyType(e) != null) continue;
            List<String> pass = e.typeIris().stream()
                    .filter(t -> t.startsWith(StandardPass.NS) || t.startsWith(Alps.NS)).toList();
            if (!pass.isEmpty() && pass.stream().noneMatch(KNOWN_TYPES::contains)) {
                notSupported(spec, e, Names.quoted(e) + " has the type " + Names.local(pass.getFirst())
                        + ", which the ontology does not know.");
            }
        }
    }

    void notSupported(boolean inSpecification, PassElement e, String message) {
        add("-", Severity.NOT_CHECKED, inSpecification ? e : null, inSpecification ? null : e,
                (inSpecification ? "Specification: " : "Implementing model: ") + message);
    }

    /**
     * The macros or guards of X that a macro or guard of Y implements. The link usually stands at the subject that only
     * holds it (an extension or a stand-alone macro subject), but may also stand at the behavior itself.
     */
    Set<String> implementedProvided(SubjectBehavior behavior) {
        Set<String> known = provided.get(behavior.iri());
        if (known == null) provided.put(behavior.iri(), known = findProvided(behavior));
        return known;
    }

    private Set<String> findProvided(SubjectBehavior behavior) {
        Set<String> result = implemented(behavior);
        for (Subject holder : y.subjects()) {
            if (!SubjectCheck.isProvider(holder) || !own(holder, y).equals(List.of(behavior))) continue;
            for (String iri : implemented(holder)) {
                if (inX(iri).orElse(null) instanceof Subject s && SubjectCheck.isProvider(s)) {
                    own(s, x).stream().filter(b -> Guard.isGuard(b) == Guard.isGuard(behavior)).forEach(b -> result.add(b.iri()));
                }
            }
        }
        return result;
    }

    /** The behaviors of a subject, without those of its extensions, which Visio lists at the extended subject too. */
    private static List<SubjectBehavior> own(Subject holder, PassProcessModel model) {
        List<SubjectBehavior> result = new ArrayList<>(holder.behaviors());
        for (Subject s : model.subjects()) {
            if (s.extendedSubject().filter(holder::equals).isPresent()) result.removeAll(s.behaviors());
        }
        return result;
    }

    /** Rule M5 for macro calls of Y: the macro may be in Y or in X. */
    void checkCalls() {
        for (State s : y.elements(State.class)) {
            for (PassElement macro : s.related(StandardPass.referencesMacroBehavior)) {
                if (s.macroBehavior().isEmpty() && inX(macro.iri()).isEmpty()) {
                    unknown("M5", s, Names.quoted(s) + " calls the macro <" + macro.iri() + ">, which is not available.");
                }
            }
        }
    }

    /**
     * Rules B17 and B21: only a macro or guard that implements one of X may contain something that implements its states
     * and transitions. Reported once for each behavior.
     */
    void checkProvidedLinks() {
        for (SubjectBehavior behavior : y.elements(SubjectBehavior.class)) {
            boolean inside = isProvided(behavior);
            Set<String> allowed = inside ? implementedProvided(behavior) : Set.of();
            List<PassElement> elements = new ArrayList<>(BehaviorCheck.states(behavior));
            elements.addAll(behavior.transitions());
            elements:
            for (PassElement e : elements) {
                for (PassElement target : implemented(e).stream().map(xElements::get).toList()) {
                    SubjectBehavior home = (target instanceof State s ? s.behavior()
                            : target instanceof Transition t ? t.behavior() : Optional.<SubjectBehavior>empty()).orElse(null);
                    if (home == null || allowed.contains(home.iri()) || !inside && !isProvided(home)) continue;
                    String what = Guard.isGuard(inside ? behavior : home) ? "guard" : "macro";
                    error(what.equals("guard") ? "B21" : "B17", target, e, inside
                            ? Names.quoted(e) + " is inside the " + what + " " + Names.quoted(behavior) + ", so it cannot implement "
                                    + Names.quoted(target) + ". Only a " + what + " that implements a " + what
                                    + " of the specification may do so, for the elements of that " + what + "."
                            : Names.quoted(e) + " implements " + Names.quoted(target) + ", which is inside a " + what
                                    + " of the specification. Only a " + what + " that implements that " + what + " may contain it.");
                    break elements;
                }
            }
        }
    }

    /** Whether a behavior is a macro or a guard, which can end by returning to where it came from. */
    static boolean isProvided(SubjectBehavior b) {
        return b.kind() == SubjectBehavior.Kind.MACRO || Guard.isGuard(b);
    }

    private static Set<String> knownTypes() {
        Set<String> result = new HashSet<>();
        for (Class<?> vocabulary : List.of(StandardPass.class, Alps.class)) {
            for (Field f : vocabulary.getFields()) {
                try {
                    if (f.getType() == String.class) result.add((String) f.get(null));
                } catch (IllegalAccessException ex) {
                    throw new IllegalStateException(ex);
                }
            }
        }
        return result;
    }
}
