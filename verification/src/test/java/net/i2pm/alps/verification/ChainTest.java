package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassProcessModel;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.stream.Stream;

import static net.i2pm.alps.verification.BehaviorRulesTest.broken;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Specifications that implement specifications: rules C1 and C2 of the design document. */
class ChainTest {

    /** A specification y:X that implements x:X; states A, B, C, F and transitions t... are linked by name. */
    private static String detailed(String rules, String extra) {
        StringBuilder links = new StringBuilder("y:P a:implements x:P .\n");
        String y = Models.spec(rules, "").replace("x:", "y:");
        Stream.of(rules.split("[^\\w]+")).filter(n -> n.matches("[ABCF]\\d?|t\\d")).distinct()
                .forEach(n -> links.append("y:%s a:implements x:%s .\n".formatted(n, n.startsWith("t") ? n : n.substring(0, 1))));
        return y + links + extra;
    }

    private static final String END = "y:K a s:DoState , s:EndState .\n";

    private static void check(String expected, String x, String y, String extra) {
        String text = detailed(y, extra);
        for (String s : new String[] {"K", "D"}) {
            if (extra.contains("y:" + s + " a ")) text = text.replace("y:" + s + " a a:GeneralAbstractState .\n", "");
        }
        VerificationReport r = Models.verify(Models.spec(x, ""), text);
        assertEquals(expected, broken(r), r.toString());
    }

    // ---------------------------------------------------------------- what an abstract Y leaves open

    @Test
    void weakerOrEqualIsNoContradiction() {
        for (String x : new String[] {"std", "trigger", "prec", "final"}) {
            for (String y : new String[] {"std", "trigger", "prec", "final"}) check("valid", "A " + x + ":t1 B", "A " + y + ":t1 B", "");
        }
        assertTrue(Models.verify(Models.spec("A std:t1 B", ""), detailed("A trigger:t1 B", "")).findings(Severity.NOTE).stream()
                .anyMatch(f -> f.rule().equals("C2")));
    }

    @Test
    void onlyWhatIsCertainCanContradict() {
        String start = "y:S a s:InitialStateOfBehavior .\ny:PB s:hasInitialState y:S .\n";
        // A drawn way to the end without B counts, whatever kinds of transitions it has.
        for (String one : new String[] {"std", "trigger", "prec", "final"}) {
            for (String two : new String[] {"std", "trigger", "prec", "final"}) {
                check("B5", "A trigger:t1 B", "A " + one + ":t1 D; D " + two + ":t8 K; B std:t5 K", END);
                check("B7", "A std:t1 B", "A " + one + ":t1 D; D " + two + ":t8 K; B std:t5 K", END);
                // The same before B: from the start to B without A.
                check("B6", "A prec:t1 B", "S " + one + ":t7 D; D " + two + ":t8 B; A std:t1 B", start);
            }
            // Y does not say how to go on after D, or how B is reached.
            check("valid", "A trigger:t1 B", "A " + one + ":t1 D; B std:t5 K", END);
            check("valid", "A prec:t1 B", "D " + one + ":t8 B; A std:t1 B", "");
        }
        check("B7", "A std:t1 B", "A std:t1 D; D std:t8 K; S std:t7 A; S std:t6 B; B std:t5 K",
                END + start);
        check("B5", "A trigger:t1 B", "A std:t1 D; D std:t8 K; B std:t5 K", END);
        // An additional exit.
        check("B5", "A trigger:t1 B", "A std:t1 B; A std:t8 K", END);
        check("B5", "A trigger:t1 B", "A std:t1 B; A prec:t8 K", END);
        // A state without an exit says nothing about how to go on.
        check("valid", "A trigger:t1 B", "A std:t1 D; B std:t5 K", END);
    }

    @Test
    void flowRestrictorsAreStillBroken() {
        // B comes after A in every model that implements this.
        for (String y : new String[] {"std", "trigger", "prec", "final"}) {
            check("B10", "A restrict:t3 B", "A " + y + ":t1 B", "");
        }
        check("valid", "A restrict:t3 B", "B trigger:t9 A", "");
        check("B10", "A restrict:t3 B", "A trigger:t9 D; D prec:t8 B", "");
    }

    @Test
    void finalTransitionsAndMissingParts() {
        check("B9", "A final:t1 B", "A std:t1 D; D std:t8 B", "");
        check("B9", "A final:t1 B", "A trigger:t1 D; D std:t8 B", "");
        // The same rules as everywhere: what X demands must be there.
        check("M2", "A std:t1 B; C", "A std:t1 B", "");
        check("B4", "A std:t1 B", "A trigger:t9 B", "");
    }

    @Test
    void groupsAndPlaceholders() {
        check("valid", "A std:t1 {B,C}", "A std:t1 {B,C}", "");
        check("valid", "A std:t1 {B,C}", "A std:t1 {B,C}; B std:t8 K; C std:t9 K", END);
        check("valid", "A trigger:t1 B", "A std:t1 {B,D}", "");
        check("valid", "{A,B} std:t1 C", "{A,B} trigger:t1 C", "");
        check("valid", "{A,B} std:t1 C", "A std:t9 B; B std:t1 C", "");
        check("B4", "{A,B} std:t1 C", "{A,B} std:t9 C", "");
        check("valid", "A trigger:t1 B", "A std:t1 D; D std:t8 K; B std:t5 K", "y:D a a:StatePlaceHolder .\n" + END);
    }

    /**
     * If one model keeps the rules of both X and an abstract Y, then Y does not contradict X. So nothing about the course
     * of Y may be reported as an error then.
     */
    @Test
    @RandomModels
    void noContradictionIfOneModelKeepsBoth() {
        Random random = new Random(20261229);
        String states = "ABCF";
        int both = 0;
        int contradictions = 0;
        for (int n = 0; n < 1500; n++) {
            List<String> x = new ArrayList<>();
            List<String> y = new ArrayList<>();
            Map<Character, List<String>> labels = new HashMap<>();
            for (int i = 1; i <= 3; i++) {
                char from = states.charAt(random.nextInt(i == 3 ? 4 : 3));
                char to = states.charAt(random.nextInt(i == 3 ? 4 : 3));
                if (from == to) continue;
                boolean restrict = i == 2 && random.nextInt(3) == 0;
                String kind = restrict ? "restrict" : List.of("std", "trigger", "prec").get(random.nextInt(3));
                if (i < 3) x.add(from + " " + kind + ":t" + i + " " + to);
                if (restrict) continue;
                y.add(from + (random.nextBoolean() ? " trigger:t" : " prec:t") + i + " " + to);
                labels.computeIfAbsent(from, k -> new ArrayList<>()).add("t" + i);
            }
            if (x.isEmpty() || y.isEmpty()) continue;
            List<Character> order = new ArrayList<>(List.of('A', 'B', 'C', 'F'));
            Collections.shuffle(order, random);
            StringBuilder i = new StringBuilder("S>" + order.getFirst());
            for (int k = 0; k < 4; k++) {
                List<String> own = labels.getOrDefault(order.get(k), List.of());
                i.append(' ').append(order.get(k)).append(own.isEmpty() ? "" : "-" + String.join(",", own)).append('>')
                        .append(k == 3 ? "E" : order.get(k + 1));
            }
            // States that only some of the rules name exist in both.
            String all = "; A; B; C";
            VerificationReport[] r = chain(Models.spec(String.join("; ", x) + all, ""), detailed(String.join("; ", y) + all, ""),
                    Models.impl(i.toString(), ""));
            if (!broken(r[2]).equals("valid")) contradictions++;
            if (!broken(r[0]).equals("valid") || !broken(r[1]).equals("valid")) continue;
            both++;
            assertEquals("valid", broken(r[2]), x + " / " + y + " / " + i + "\n" + r[2]);
        }
        assertTrue(both > 100 && contradictions > 20, both + " " + contradictions);
    }

    // ---------------------------------------------------------------- several specifications

    private static VerificationReport[] chain(String b, String c, String i) {
        PassProcessModel x = one(b);
        PassProcessModel y = one(c);
        PassProcessModel z = one(i.replace("y:", "z:").replace("x:", "y:"));
        return Models.verifyAll(List.of(x, y), z, Mode.OPEN_WORLD).toArray(VerificationReport[]::new);
    }

    private static PassProcessModel one(String turtle) {
        return ModelVerifier.choose(Models.load("@prefix z: <http://example.org/z#> .\n" + turtle), null);
    }

    /** B says final, C only standard: C is fine, and the rule of B still holds for the model that implements C. */
    @Test
    void rulesStayInForce() {
        String b = Models.spec("A final:t1 B", "");
        String c = detailed("A std:t1 B", "");
        VerificationReport[] good = chain(b, c, Models.impl("S>A A-t1>B B>E", ""));
        assertEquals(3, good.length);
        for (VerificationReport r : good) assertEquals("valid", broken(r), r.toString());
        VerificationReport[] bad = chain(b, c, Models.impl("S>A A-t1>D D>B B>E", ""));
        assertEquals("B9", broken(bad[0]), bad[0].toString());
        assertEquals("valid", broken(bad[1]), bad[1].toString());
        assertEquals("valid", broken(bad[2]), bad[2].toString());
        assertTrue(bad[2].implementation().iri().equals("http://example.org/y#X") && bad[2].specification().iri().equals("http://example.org/x#X"));
        // Nothing about links to models that are there.
        assertTrue(Stream.of(good).noneMatch(r -> r.toString().contains("[M5]") || r.toString().contains("[C1]")), good[0] + "" + good[1]);
    }

    @Test
    void whatOnlyTheFirstSpecificationSays() {
        // C adds F and leaves the order of A and B open; I keeps C, but not B.
        String b = Models.spec("A std:t1 B", "");
        String c = detailed("A prec:t1 B; B trigger:t9 F", "").replace("y:F a:implements x:F .\n", "");
        VerificationReport[] r = chain(b, c, Models.impl("S>A A-t1>B A>E B-t9>F F>E", ""));
        assertEquals("B7", broken(r[0]), r[0].toString());
        assertEquals("valid", broken(r[1]), r[1].toString());
        assertEquals("valid", broken(r[2]), r[2].toString());
    }

    @Test
    void messagesThroughTheModelBetween() {
        String exchange = "%1$s:Q a s:InterfaceSubject . %1$s:M a s:MessageSpecification . %1$s:%2$s s:contains %1$s:Q , %1$s:M , %1$s:Ex .\n"
                + "%1$s:Ex a s:MessageExchange ; s:hasSender %1$s:P ; s:hasReceiver %1$s:Q ; s:hasMessageType %1$s:M .\n";
        String b = Models.spec("A std:t1 B", "") + exchange.formatted("x", "X");
        for (String link : new String[] {"a:implements", "rdfs:subClassOf"}) {
            String c = detailed("A std:t1 B", "") + exchange.formatted("y", "X") + "y:Q a:implements x:Q . y:M a:implements x:M .\n";
            String i = Models.impl("S>A A-t1>B B>E", exchange.formatted("y", "Y") + "y:Q a:implements x:Q . y:M " + link + " x:M .\n");
            for (VerificationReport r : chain(b, c, i)) assertEquals("valid", broken(r), r.toString());
        }
    }

    @Test
    void aMissingSpecificationIsReported() {
        PassProcessModel c = one(detailed("A std:t1 B", ""));
        PassProcessModel i = one(Models.impl("S>A A-t1>B B>E", "").replace("y:", "z:").replace("x:", "y:"));
        VerificationReport r = Models.verify(c, i, Mode.OPEN_WORLD);
        assertEquals("valid", broken(r));
        assertTrue(r.findings(Severity.WARNING).stream().anyMatch(f -> f.rule().equals("C1")), r.toString());
        assertEquals(VerificationReport.Result.NOT_FULLY_CHECKED, Models.verify(c, i, Mode.STRICT).result());
        assertThrows(IllegalArgumentException.class, () -> ModelVerifier.verifyAll(List.of(c, c), i, Mode.STRICT, List.of()));
        assertThrows(IllegalArgumentException.class, () -> ModelVerifier.verifyAll(List.of(), i, Mode.STRICT, List.of()));
    }

    /** Extensions of the model between: links go to what they replaced. */
    @Test
    void extensionsInTheModelBetween() {
        String b = Models.spec("A std:t1 B", "");
        String layer = "y:PX a a:SubjectExtension ; a:extends y:P ; s:containsBehavior y:PXB . y:X s:contains y:LX .\n"
                + "y:LX a a:ExtensionLayer ; s:contains y:PX . y:PXB a a:ExtensionBehavior ; s:contains y:JA , y:JB , y:D7 , y:e1 , y:e2 .\n"
                + "y:JA a s:StateReference ; s:references y:A . y:JB a s:StateReference ; s:references y:B . y:D7 a a:GeneralAbstractState .\n"
                + "y:e1 a s:DoTransition ; s:hasSourceState y:JA ; s:hasTargetState y:D7 . y:e2 a s:DoTransition ; s:hasSourceState y:D7 ; s:hasTargetState y:JB .\n";
        String c = detailed("A std:t1 B", layer);
        String i = Models.impl("S>A A-t1>D D-e2>B B>E", "y:D a:implements x:D7 .\n");
        for (VerificationReport r : chain(b, c, i)) assertEquals("valid", broken(r), r.toString());
    }

    // ---------------------------------------------------------------- command line

    @Test
    void commandLine(@TempDir Path folder) throws IOException {
        String b = write(folder, "b.ttl", Models.spec("A final:t1 B", ""));
        String c = write(folder, "c.ttl", detailed("A std:t1 B", ""));
        String z = "@prefix z: <http://example.org/z#> .\n";
        String bad = write(folder, "bad.ttl", z + Models.impl("S>A A-t1>D D>B B>E", "").replace("y:", "z:").replace("x:", "y:"));
        String good = write(folder, "good.ttl", z + Models.impl("S>A A-t1>B B>E", "").replace("y:", "z:").replace("x:", "y:"));
        assertEquals(0, Main.run(new String[] {c, bad}));
        assertEquals(1, Main.run(new String[] {b, c, bad}));
        assertEquals(0, Main.run(new String[] {b, c, good, "--json"}));
        assertEquals(2, Main.run(new String[] {b, c, good, "--spec-model", "nothing"}));
        assertEquals(2, Main.run(new String[] {b}));
        String all = write(folder, "all.ttl", Models.spec("A final:t1 B", "") + detailed("A std:t1 B", ""));
        assertEquals(1, Main.run(new String[] {all, bad, "--spec-model", "http://example.org/x#X", "--spec-model", "http://example.org/y#X"}));
        assertEquals(0, Main.run(new String[] {all, good, "--spec-model", "http://example.org/x#X", "--spec-model", "http://example.org/y#X"}));
        assertEquals(2, Main.run(new String[] {all, good}));
    }

    private static String write(Path folder, String name, String turtle) throws IOException {
        return Files.writeString(folder.resolve(name), Models.PREFIXES + turtle).toString();
    }
}
