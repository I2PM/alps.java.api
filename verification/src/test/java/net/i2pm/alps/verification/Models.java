package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.RdfFormat;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

/** Builds small models from short texts, as Turtle files of their own. */
final class Models {

    static final String PREFIXES = """
            @prefix s: <http://www.i2pm.net/standard-pass-ont#> .
            @prefix a: <http://www.imi.kit.edu/abstract-pass-ont#> .
            @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
            @prefix x: <http://example.org/x#> .
            @prefix y: <http://example.org/y#> .
            """;

    private Models() { }

    static PassDocument load(String turtle) {
        try {
            return SharedCases.loaded(PassDocument.load(new ByteArrayInputStream((PREFIXES + turtle).getBytes(StandardCharsets.UTF_8)),
                    RdfFormat.TURTLE, "http://example.org/base"), PREFIXES + turtle);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    /** Verifies two models given as Turtle: {@code x:X} and {@code y:Y}. */
    static VerificationReport verify(String x, String y, Mode mode) {
        return verify(ModelVerifier.choose(load(x), null), ModelVerifier.choose(load(y), null), mode);
    }

    static VerificationReport verify(PassProcessModel x, PassProcessModel y, Mode mode, String... withoutLayers) {
        return verifyAll(List.of(x), y, mode, withoutLayers).getFirst();
    }

    /** All tests verify through this method, so that their cases can be shared with other languages. */
    static List<VerificationReport> verifyAll(List<PassProcessModel> specifications, PassProcessModel y, Mode mode, String... withoutLayers) {
        return SharedCases.verified(specifications, y, mode, List.of(withoutLayers),
                ModelVerifier.verifyAll(specifications, y, mode, List.of(withoutLayers)));
    }

    static VerificationReport verify(String x, String y) {
        return verify(x, y, Mode.OPEN_WORLD);
    }

    // ---------------------------------------------------------------- behaviors

    /**
     * A specification with one subject. Rules look like {@code "A trigger:t1 B"}, groups like {@code {B,C}}; the kinds
     * are std, trigger, prec, final, advice, restrict and restrict2 (both directions). {@code extra} is more Turtle, for
     * example another type for a state. All states are general abstract states unless {@code extra} types them.
     */
    static String spec(String rules, String extra) {
        StringBuilder sb = new StringBuilder();
        Set<String> contents = rules(rules, extra, sb);
        return "# Rules: " + rules + "\n" + """
                x:X a s:PASSProcessModel ; s:contains x:P .
                x:P a a:AbstractSubject ; s:containsBaseBehavior x:PB .
                x:PB a s:SubjectBaseBehavior ; s:contains %s .
                """.formatted(join("x:", contents)) + sb + extra;
    }

    /** A macro of the specification, called by {@code caller}; R is the return to origin. */
    static String specMacro(String id, String caller, String start, String rules) {
        StringBuilder sb = new StringBuilder();
        String fixed = "x:R a s:GenericReturnToOriginReference .\n";
        Set<String> contents = rules(rules, fixed, sb);
        return "x:%s s:referencesMacroBehavior x:%s .\nx:P s:containsBehavior x:%s .\n".formatted(caller, id, id)
                + "x:%s a s:MacroBehavior ; s:hasInitialState x:%s ; s:contains %s .\n".formatted(id, start, join("x:", contents)) + sb + fixed;
    }

    private static Set<String> rules(String rules, String extra, StringBuilder sb) {
        Set<String> contents = new TreeSet<>();
        for (String rule : rules.split(";")) {
            String[] part = rule.strip().split(" ");
            String from = end(part[0], contents, sb, extra);
            if (part.length == 1) continue;
            String to = end(part[2], contents, sb, extra);
            String[] kind = part[1].split(":");
            String type = switch (kind[0]) {
                case "std" -> "s:DoTransition";
                case "trigger" -> "a:TriggerDoTransition";
                case "prec" -> "a:PrecedenceDoTransition";
                case "final" -> "a:FinalizedDoTransition";
                case "advice" -> "a:AdviceDoTransition";
                default -> "a:FlowRestrictor";
            };
            contents.add(kind[1]);
            sb.append("x:%s a %s ; s:hasSourceState x:%s ; s:hasTargetState x:%s ; s:hasModelComponentID \"%s\" %s.\n"
                    .formatted(kind[1], type, from, to, kind[1],
                            kind[0].equals("restrict2") ? "; a:isBiDirectional true " : ""));
        }
        return contents;
    }

    private static String end(String text, Set<String> contents, StringBuilder sb, String extra) {
        if (!text.startsWith("{")) {
            state(text, contents, sb, extra);
            return text;
        }
        String id = "G_" + text.replaceAll("\\W", "");
        Set<String> members = new LinkedHashSet<>(List.of(text.substring(1, text.length() - 1).split(",")));
        members.forEach(m -> state(m, contents, sb, extra));
        if (contents.add(id)) sb.append("x:%s a a:GroupState ; s:contains %s .\n".formatted(id, join("x:", members)));
        return id;
    }

    private static void state(String id, Set<String> contents, StringBuilder sb, String extra) {
        if (contents.add(id) && !extra.contains("x:" + id + " a ")) sb.append("x:%s a a:GeneralAbstractState .\n".formatted(id));
    }

    /**
     * An implementation with one subject: transitions like {@code "S>A A-t1>B"}. It starts in S and ends in E. The
     * state {@code A} implements {@code x:A}, and so does {@code A2}; {@code A_B} implements both; S, E and names
     * starting with D implement nothing. A transition implements the transitions of X it is labelled with
     * ({@code -t1,t2>}); labels starting with n implement nothing.
     */
    static String impl(String transitions, String extra) {
        StringBuilder sb = new StringBuilder();
        Set<String> contents = transitions(transitions, "T", extra, sb);
        return "# Behavior: " + transitions + "\n" + """
                y:Y a s:PASSProcessModel ; s:contains y:P .
                y:P a s:FullySpecifiedSubject ; a:implements x:P ; s:containsBaseBehavior y:PB .
                y:PB a s:SubjectBaseBehavior ; s:hasInitialState y:S ; s:contains %s .
                """.formatted(join("y:", contents)) + sb + extra;
    }

    /** A macro of the implementation; it starts with the first state, and names starting with R return to the origin. */
    static String implMacro(String id, String transitions) {
        StringBuilder sb = new StringBuilder();
        Set<String> contents = transitions(transitions, id + "T", "", sb);
        return "y:P s:containsBehavior y:%s .\ny:%s a s:MacroBehavior ; s:hasInitialState y:%s ; s:contains %s .\n"
                .formatted(id, id, transitions.strip().split("[->]")[0], join("y:", contents)) + sb;
    }

    /**
     * A guard of the implementation, like {@link #implMacro}. Names starting with J continue in the state named after it
     * (JB in B), names ending with K are end states. {@code guarded} are the states it guards, or empty for all.
     */
    static String implGuard(String id, String transitions, String guarded) {
        return implMacro(id, transitions).replace("s:MacroBehavior", "s:GuardBehavior") + guards("y:", id, guarded);
    }

    /** A guard of the specification with the first state F; R returns, J and K are as in {@link #implGuard}. */
    static String specGuard(String id, String rules, String guarded) {
        StringBuilder sb = new StringBuilder();
        String fixed = "x:R a s:GenericReturnToOriginReference .\nx:JA a s:StateReference ; s:references x:A .\n"
                + "x:JB a s:StateReference ; s:references x:B .\nx:JC a s:StateReference ; s:references x:C .\nx:HK a s:DoState , s:EndState .\n";
        Set<String> contents = rules(rules, fixed, sb);
        return "x:P s:containsBehavior x:%s .\nx:%s a s:GuardBehavior ; s:hasInitialState x:F ; s:contains %s .\n"
                .formatted(id, id, join("x:", contents)) + sb + fixed + guards("x:", id, guarded);
    }

    private static String guards(String prefix, String id, String guarded) {
        return guarded.isEmpty() ? "" : "%s%s s:guardsState %s .\n".formatted(prefix, id, join(prefix, List.of(guarded.split(","))));
    }

    static String calls(String state, String macro) {
        return "y:%s s:referencesMacroBehavior y:%s .\n".formatted(state, macro);
    }

    private static Set<String> transitions(String transitions, String prefix, String extra, StringBuilder sb) {
        Set<String> contents = new TreeSet<>();
        int count = 0;
        for (String t : transitions.strip().split("\\s+")) {
            String[] ends = t.split(">");
            String from = ends[0].contains("-") ? ends[0].substring(0, ends[0].indexOf('-')) : ends[0];
            String labels = ends[0].contains("-") ? ends[0].substring(ends[0].indexOf('-') + 1) : "";
            for (String s : new String[] {from, ends[1]}) {
                if (!contents.add(s)) continue;
                if (!extra.contains("y:" + s + " a ")) sb.append((s.startsWith("R") ? "y:%s a s:GenericReturnToOriginReference %s .\n"
                        : s.startsWith("J") ? "y:%s a s:StateReference ; s:references y:" + s.substring(1) + " %s .\n" : "y:%s a s:DoState %s .\n").formatted(s, s.equals("S") ? ", s:InitialStateOfBehavior"
                        : s.equals("E") || s.endsWith("K") ? ", s:EndState" : ""));
                if (s.matches("[ABCFGH].*")) sb.append("y:%s a:implements %s .\n".formatted(s, join("x:", List.of(s.replaceAll("\\d", "").split("_")))));
            }
            String id = prefix + count++;
            contents.add(id);
            if (!extra.contains("y:" + id + " a ")) sb.append("y:%s a s:DoTransition .\n".formatted(id));
            sb.append("y:%s s:hasSourceState y:%s ; s:hasTargetState y:%s .\n".formatted(id, from, ends[1]));
            for (String l : labels.split(",")) {
                if (!l.isEmpty() && !l.startsWith("n")) sb.append("y:%s a:implements x:%s .\n".formatted(id, l));
            }
        }
        return contents;
    }

    private static String join(String prefix, Collection<String> names) {
        return String.join(" , ", new TreeSet<>(names).stream().map(n -> prefix + n).toList());
    }
}
