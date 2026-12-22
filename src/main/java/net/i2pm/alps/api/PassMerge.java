package net.i2pm.alps.api;

import net.i2pm.alps.core.CanonicalTurtle;
import net.i2pm.alps.core.GraphDocument;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;

/**
 * Three-way merge of PASS documents: two edits ({@code ours}, {@code theirs}) of a common earlier version
 * ({@code base}) are combined into one document, and the places where both edits collide are reported as conflicts.
 * The rules are those of alps.conformance's FORMAT.md, the same in every PASS library:
 * <ul>
 *   <li>What either side removed is removed, what either side added is added. The documents are compared by the
 *       statements of their canonical form, so the direction in which a tool wrote a link does not matter.</li>
 *   <li>{@code VALUE}: both sides changed a value that can only have one (a label in one language, a transition's
 *       target, a behavior's initial state, a duration, ...) differently. The merged document then has both values.</li>
 *   <li>{@code DELETED}: one side deleted an element that the other side changed.</li>
 *   <li>{@code INVALID}: the merged document has a validation error that neither side had.</li>
 * </ul>
 * <pre>
 * PassMerge.Result r = PassMerge.threeWay(base, ours, theirs);
 * r.merged().save(Path.of("model.ttl"), RdfFormat.CANONICAL_TURTLE);
 * r.conflicts().forEach(System.out::println);
 * </pre>
 */
public final class PassMerge {

    /** The properties the validation shapes allow at most once per element. */
    static final Set<String> SINGLE_VALUED = Set.of(
            "hasModelComponentID", "hasPriorityNumber", "hasInitialState", "hasSourceState", "hasTargetState",
            "hasTransitionCondition", "hasMessageType", "hasSender", "hasReceiver", "containsPayloadDescription",
            "hasFunctionSpecification", "hasMaximumSubjectInstanceRestriction", "references",
            "referencesMacroBehavior", "requiresMessageSentFrom", "requiresMessageSentTo",
            "requiresPerformedMessageExchange", "requiresReceptionOfMessage", "requiresSendingOfMessage")
            .stream().map(n -> CanonicalTurtle.iriTerm("http://www.i2pm.net/standard-pass-ont#" + n))
            .collect(Collectors.toUnmodifiableSet());
    static final String ALPS_EXTENDS = CanonicalTurtle.iriTerm("http://www.imi.kit.edu/abstract-pass-ont#extends");

    /** The kind of a conflict. */
    public enum Kind {
        /** Both sides changed a single-valued property differently. */
        VALUE,
        /** One side deleted an element the other side changed. */
        DELETED,
        /** The merge produced a validation error neither side had. */
        INVALID
    }

    /** A conflict; {@link #text()} is its line in the conformance suite's {@code conflicts.txt}. */
    public record Conflict(Kind kind, String text) {
        @Override
        public String toString() {
            return text;
        }
    }

    /** The merged document and the conflicts, sorted by their text. */
    public record Result(PassDocument merged, List<Conflict> conflicts) {
        /** Whether the merge needs no decision. */
        public boolean clean() {
            return conflicts.isEmpty();
        }
    }

    private PassMerge() {
    }

    /**
     * Merges {@code ours} and {@code theirs}, two edits of {@code base}. The documents are not changed.
     *
     * @throws IllegalArgumentException if the canonical form refuses one of the documents (see
     *                                  {@link RdfFormat#CANONICAL_TURTLE})
     */
    public static Result threeWay(PassDocument base, PassDocument ours, PassDocument theirs) {
        List<CanonicalTurtle.Terms> b = terms(base);
        List<CanonicalTurtle.Terms> o = terms(ours);
        List<CanonicalTurtle.Terms> t = terms(theirs);
        Set<String> bLines = lines(b), oLines = lines(o), tLines = lines(t);

        // (B - ((B - O) u (B - T))) u (O - B) u (T - B)
        TreeSet<String> merged = new TreeSet<>();
        for (String l : bLines) if (oLines.contains(l) && tLines.contains(l)) merged.add(l);
        for (String l : oLines) if (!bLines.contains(l)) merged.add(l);
        for (String l : tLines) if (!bLines.contains(l)) merged.add(l);

        PassDocument result;
        try {
            String text = String.join("\n", merged) + "\n";
            result = PassDocument.load(new ByteArrayInputStream(text.getBytes(StandardCharsets.UTF_8)),
                    RdfFormat.N_TRIPLES, ours.baseIri());
        } catch (IOException e) {
            throw new IllegalStateException("The merged statements could not be read: " + e.getMessage(), e);
        }

        List<Conflict> conflicts = new ArrayList<>();
        valueConflicts(b, o, t, conflicts);
        deleteConflicts(b, o, t, bLines, conflicts);
        invalidConflicts(result, ours, theirs, conflicts);
        conflicts.sort(Comparator.comparing(Conflict::text));
        return new Result(result, List.copyOf(conflicts));
    }

    private static List<CanonicalTurtle.Terms> terms(PassDocument doc) {
        return ((GraphDocument) doc).canonicalTerms();
    }

    private static Set<String> lines(List<CanonicalTurtle.Terms> terms) {
        Set<String> result = new HashSet<>();
        for (CanonicalTurtle.Terms s : terms) result.add(s.line());
        return result;
    }

    // ---------------------------------------------------------------- VALUE

    private static void valueConflicts(List<CanonicalTurtle.Terms> b, List<CanonicalTurtle.Terms> o,
                                       List<CanonicalTurtle.Terms> t, List<Conflict> conflicts) {
        Map<String, Set<String>> vb = byKey(b), vo = byKey(o), vt = byKey(t);
        Set<String> keys = new TreeSet<>(vb.keySet());
        keys.addAll(vo.keySet());
        keys.addAll(vt.keySet());
        for (String key : keys) {
            Set<String> sb = vb.getOrDefault(key, Set.of()), so = vo.getOrDefault(key, Set.of()),
                    st = vt.getOrDefault(key, Set.of());
            if (so.equals(sb) || st.equals(sb) || so.equals(st)) continue;
            String predicate = key.split(" ", 3)[1];
            boolean single = SINGLE_VALUED.contains(predicate) || predicate.equals(ALPS_EXTENDS);
            if (!single) {
                single = true;
                for (Set<String> values : List.of(sb, so, st)) {
                    for (String v : values) if (!v.startsWith("\"")) single = false;
                }
            }
            if (single) {
                conflicts.add(new Conflict(Kind.VALUE, "VALUE " + key + " | base: " + values(sb) + " | ours: "
                        + values(so) + " | theirs: " + values(st)));
            }
        }
    }

    /** Objects by key: subject, predicate and, for a literal with a language tag, " @tag". */
    private static Map<String, Set<String>> byKey(List<CanonicalTurtle.Terms> statements) {
        Map<String, Set<String>> result = new HashMap<>();
        for (CanonicalTurtle.Terms s : statements) {
            String key = s.subject() + " " + s.predicate();
            String language = language(s.object());
            if (language != null) key += " @" + language;
            result.computeIfAbsent(key, k -> new HashSet<>()).add(s.object());
        }
        return result;
    }

    /** The language tag of a literal term, or null. */
    private static String language(String term) {
        if (!term.startsWith("\"")) return null;
        int close = term.lastIndexOf('"');
        return close + 1 < term.length() && term.charAt(close + 1) == '@' ? term.substring(close + 2) : null;
    }

    private static String values(Set<String> values) {
        if (values.isEmpty()) return "-";
        List<String> sorted = new ArrayList<>(values);
        sorted.sort(Comparator.naturalOrder());
        return String.join(" ", sorted);
    }

    // ---------------------------------------------------------------- DELETED

    private static void deleteConflicts(List<CanonicalTurtle.Terms> b, List<CanonicalTurtle.Terms> o,
                                        List<CanonicalTurtle.Terms> t, Set<String> bLines, List<Conflict> conflicts) {
        Set<String> bSubjects = subjects(b), oSubjects = subjects(o), tSubjects = subjects(t);
        Set<String> oChanged = mentionedInAdded(o, bLines), tChanged = mentionedInAdded(t, bLines);
        for (String s : bSubjects) {
            if (!s.startsWith("<")) continue;   // blank nodes get new names when they change
            if (!oSubjects.contains(s) && tChanged.contains(s)) {
                conflicts.add(new Conflict(Kind.DELETED, "DELETED " + s + " | deleted in ours, changed in theirs"));
            }
            if (!tSubjects.contains(s) && oChanged.contains(s)) {
                conflicts.add(new Conflict(Kind.DELETED, "DELETED " + s + " | deleted in theirs, changed in ours"));
            }
        }
    }

    private static Set<String> subjects(List<CanonicalTurtle.Terms> statements) {
        Set<String> result = new HashSet<>();
        for (CanonicalTurtle.Terms s : statements) result.add(s.subject());
        return result;
    }

    private static Set<String> mentionedInAdded(List<CanonicalTurtle.Terms> side, Set<String> bLines) {
        Set<String> result = new HashSet<>();
        for (CanonicalTurtle.Terms s : side) {
            if (bLines.contains(s.line())) continue;
            result.add(s.subject());
            result.add(s.object());
        }
        return result;
    }

    // ---------------------------------------------------------------- INVALID

    private static void invalidConflicts(PassDocument merged, PassDocument ours, PassDocument theirs,
                                         List<Conflict> conflicts) {
        ValidationOptions defaults = ValidationOptions.defaults();
        Set<String> known = new HashSet<>();
        for (PassDocument side : List.of(ours, theirs)) {
            for (ValidationIssue i : side.validate(defaults).issues()) known.add(key(i));
        }
        for (ValidationIssue i : merged.validate(defaults).errors()) {
            if (!known.contains(key(i))) {
                conflicts.add(new Conflict(Kind.INVALID, "INVALID " + i.rule() + " " + i.elementIri() + " | "
                        + i.message().replace("\r\n", " ").replace('\n', ' ').replace('\r', ' ')));
            }
        }
    }

    private static String key(ValidationIssue i) {
        return i.rule() + "\n" + i.elementIri() + "\n" + i.message();
    }
}
