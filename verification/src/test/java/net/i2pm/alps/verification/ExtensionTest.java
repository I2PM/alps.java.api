package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassDocument;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.stream.Stream;

import static net.i2pm.alps.verification.BehaviorRulesTest.broken;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Extension layers: rules E1 to E5 of the design document. */
class ExtensionTest {

    /**
     * An extension of y:P on a layer of its own. States starting with J refer to a state of the base: {@code JA-t1>D1 D1>JB}
     * replaces the exit of A.
     */
    private static String extension(String id, int priority, String extended, String transitions) {
        String behavior = Models.implMacro(id + "B", transitions).replace("s:MacroBehavior", "a:ExtensionBehavior")
                .replace("y:P s:containsBehavior", "y:" + id + " s:containsBehavior").replaceAll("s:hasInitialState y:\\w+ ;", "")
                .replaceAll("y:J", "y:" + id + "J");
        return "y:%1$s a a:SubjectExtension ; a:extends y:%2$s .\ny:L%1$s a a:ExtensionLayer ; s:contains y:%1$s ; s:hasPriorityNumber %3$d .\n"
                .formatted(id, extended, priority) + "y:Y s:contains y:L" + id + " .\n" + behavior;
    }

    private static VerificationReport verify(String rules, String base, String extra) {
        return Models.verify(Models.spec(rules, ""), Models.impl(base, extra));
    }

    private static void check(String expected, String rules, String base, String extra) {
        VerificationReport r = verify(rules, base, extra);
        assertEquals(expected, broken(r), r.toString());
    }

    private static final String BASE = "S>A A-t1>B B>E";

    @Test
    void theCombinedBehaviorCounts() {
        String insert = extension("PX", 1, "P", "JA>D1 D1>JB");
        check("valid", "A std:t1 B", BASE, insert);
        check("B9", "A final:t1 B", BASE, insert);
        check("valid", "A final:t1 B", BASE, "");
        // The extension leads past B.
        check("B7", "A std:t1 B", BASE, extension("PX", 1, "P", "JA>D1 D1>JE"));
        check("B7", "A std:t1 B", BASE, extension("PX", 1, "P", "JA>EK"));
        // It adds what the base lacks.
        check("B4 M2", "A std:t1 B; B std:t2 C", "S>A A-t1>B B>E", "");
        check("valid", "A std:t1 B; B std:t2 C", "S>A A-t1>B B>E", extension("PX", 1, "P", "JB-t2>C C>JE"));
        assertTrue(verify("A std:t1 B", BASE, insert).toString().contains("was combined with"));
    }

    @Test
    void anotherConditionAddsAnExit() {
        String label = "y:PXBT0 rdfs:label \"urgent\" .\n";
        // Both exits exist now: the additional one must lead back or on.
        check("valid", "A std:t1 B", BASE, extension("PX", 1, "P", "JA>D1 D1>JB") + label);
        check("B7", "A std:t1 B", BASE, extension("PX", 1, "P", "JA>EK") + label);
    }

    private static final String MESSAGES = """
            y:M a s:MessageSpecification . y:N a s:MessageSpecification . y:Q a s:InterfaceSubject . y:Z a s:InterfaceSubject .
            y:Y s:contains y:M , y:N , y:Q , y:Z .
            """;

    private static String condition(String t, String kind, String message, String partner) {
        boolean sends = kind.equals("Send");
        return "y:%1$s a s:%2$sTransition ; s:hasTransitionCondition y:%1$sC . y:%1$sC a s:%2$sTransitionCondition ; s:%3$s y:%4$s ; s:%5$s y:%6$s .\n"
                .formatted(t, kind, sends ? "requiresSendingOfMessage" : "requiresReceptionOfMessage", message,
                        sends ? "requiresMessageSentTo" : "requiresMessageSentFrom", partner);
    }

    /** Fig. 4 and 5 of the paper: the reply now first leads to informing C. */
    @Test
    void theSameMessageReplaces() {
        String base = MESSAGES + "y:A a s:ReceiveState .\n" + condition("T1", "Receive", "M", "Q");
        String same = extension("PX", 1, "P", "JA>EK") + condition("PXBT0", "Receive", "M", "Q");
        check("B7", "A std:t1 B", BASE, base + same.replace("y:PXBT0 a s:DoTransition .\n", ""));
        // The old exit is gone, so B is never reached.
        assertTrue(verify("A std:t1 B", BASE, base + same.replace("y:PXBT0 a s:DoTransition .\n", "")).toString().contains("no run ever gets there"));
        String good = extension("PX", 1, "P", "JA>D1 D1>JB").replace("y:PXBT0 a s:DoTransition .\n", "");
        check("valid", "A std:t1 B", BASE, base + good + condition("PXBT0", "Receive", "M", "Q"));
        // Another message, or the same from somebody else, is another exit.
        for (String other : new String[] {condition("PXBT0", "Receive", "N", "Q"), condition("PXBT0", "Receive", "M", "Z")}) {
            VerificationReport r = verify("A std:t1 B", BASE, base + same.replace("y:PXBT0 a s:DoTransition .\n", "")
                    .replace(condition("PXBT0", "Receive", "M", "Q"), other));
            assertEquals("B7", broken(r), r.toString());
            assertTrue(!r.toString().contains("no run ever gets there"), r.toString());
        }
    }

    /** A send state has only one send transition: a new one replaces it and changes the meaning. */
    @Test
    void sendStates() {
        String base = MESSAGES + "y:A a s:SendState .\n" + condition("T1", "Send", "M", "Q");
        String to = extension("PX", 1, "P", "JA>D1 D1>JB").replace("y:PXBT0 a s:DoTransition .\n", "");
        check("valid", "A std:t1 B", BASE, base + to + condition("PXBT0", "Send", "M", "Q"));
        check("B4", "A std:t1 B", BASE, base + to + condition("PXBT0", "Send", "N", "Q"));
        // The modeler of the extension says that it still implements the transition.
        check("valid", "A std:t1 B", BASE, base + to + condition("PXBT0", "Send", "N", "Q") + "y:PXBT0 a:implements x:t1 .\n");
        String two = extension("PX", 1, "P", "JA>D1 JA>D2 D1>JB D2>JB").replace("y:PXBT0 a s:DoTransition .\n", "").replace("y:PXBT1 a s:DoTransition .\n", "");
        check("E2", "A std:t1 B", BASE, base + two + condition("PXBT0", "Send", "M", "Q") + condition("PXBT1", "Send", "N", "Q"));
    }

    @Test
    void severalLayers() {
        String good = "JA>D1 D1>JB";
        String bad = "JA>EK";
        // The more important one replaces the transition, the other one has no effect.
        check("valid", "A std:t1 B", BASE, extension("PX", 1, "P", good) + extension("PZ", 2, "P", bad));
        check("B7", "A std:t1 B", BASE, extension("PX", 2, "P", good) + extension("PZ", 1, "P", bad));
        // An extension of an extension comes after it, whatever the numbers say.
        check("B7", "A std:t1 B", BASE, extension("PX", 1, "P", good) + extension("PZ", 2, "PX", bad));
        check("B7", "A std:t1 B", BASE, extension("PX", 1, "P", good) + extension("PZ", 2, "PX", "JD1>EK"));
        // At different places both apply.
        check("valid", "A std:t1 B; B std:t2 C", "S>A A-t1>B B-t2>C C>E", extension("PX", 1, "P", good) + extension("PZ", 2, "P", "JB>D2 D2>JC"));
        check("B7", "A std:t1 B; B std:t2 C", "S>A A-t1>B B-t2>C C>E", extension("PX", 1, "P", good) + extension("PZ", 2, "P", "JB>EK"));
    }

    @Test
    void layersCanBeLeftOut() {
        PassDocument x = Models.load(Models.spec("A std:t1 B", ""));
        PassDocument y = Models.load(Models.impl(BASE, extension("PX", 1, "P", "JA>D1 D1>JB") + extension("PZ", 1, "P", "JB>D2 D2>JE")
                + extension("PW", 0, "P", "JA>EK")));
        String before = y.contentHash();
        assertEquals("B7", broken(without(x, y)));
        assertEquals("valid", broken(without(x, y, "http://example.org/y#LPW")));
        assertEquals("valid", broken(without(x, y, "http://example.org/y#LPW", "http://example.org/y#LPX", "http://example.org/y#LPZ")));
        assertThrows(IllegalArgumentException.class, () -> without(x, y, "nothing"));
        // The original has not changed.
        assertEquals("B7", broken(without(x, y)));
        assertEquals(before, y.contentHash());
    }

    private static VerificationReport without(PassDocument x, PassDocument y, String... layers) {
        return ModelVerifier.verify(x.processModels().getFirst(), y.processModels().getFirst(), Mode.OPEN_WORLD, List.of(layers));
    }

    @Test
    void linksOfAnExtension() {
        String extension = extension("PX", 1, "P", "JB-t2>C C>JE");
        String rules = "A std:t1 B; B std:t2 C";
        check("valid", rules, BASE, extension + "y:PX a:implements x:P .\n");
        // Only the extension says what the subject implements.
        String y = Models.impl(BASE, extension + "y:PX a:implements x:P .\n").replace("s:FullySpecifiedSubject ; a:implements x:P", "s:FullySpecifiedSubject");
        assertEquals("valid", broken(Models.verify(Models.spec(rules, ""), y)));
    }

    // ---------------------------------------------------------------- X has extensions

    private static String inX(String turtle) {
        return turtle.replaceAll("y:(\\w+) a:implements x:\\w+( , x:\\w+)* \\.", "").replace("y:", "x:").replace("x:Y ", "x:X ");
    }

    @Test
    void extensionsOfTheSpecification() {
        // X: after A comes B; the extension wants F in between.
        String extension = inX(extension("PX", 1, "P", "JA>F F>JB"));
        String x = Models.spec("A std:t1 B", extension);
        assertEquals("M2", broken(Models.verify(x, Models.impl(BASE, ""))));
        // Y may link to the new transition or to the one it replaces, and also to the reference.
        for (String label : new String[] {"t1", "PXBT0"}) {
            VerificationReport r = Models.verify(x, Models.impl("S>A A-" + label + ">F F-PXBT1>B B>E", ""));
            assertEquals("valid", broken(r), r.toString());
        }
        assertEquals("B7", broken(Models.verify(x, Models.impl("S>A A-t1>F F-PXBT1>E B>E", ""))));
        String viaReference = Models.impl("S>D1 D1-t1>F F-PXBT1>B B>E", "y:D1 a:implements x:PXJA .\n");
        assertEquals("valid", broken(Models.verify(x, viaReference)));
    }

    @Test
    void bothHaveExtensions() {
        String x = Models.spec("A std:t1 B", inX(extension("PX", 1, "P", "JA>F F>JB")));
        String y = Models.impl("S>A A-t1>B B>E", extension("PX", 1, "P", "JA>F F-PXBT1>JB"));
        assertEquals("valid", broken(Models.verify(x, y)));
        // Both in one document.
        PassDocument one = Models.load(x + "\n" + y);
        VerificationReport r = ModelVerifier.verify(ModelVerifier.choose(one, "http://example.org/x#X"), ModelVerifier.choose(one, "http://example.org/y#Y"));
        assertEquals("valid", broken(r), r.toString());
    }

    // ---------------------------------------------------------------- finalized, and what cannot be combined

    @Test
    void finalizedElementsAreNotExtended() {
        String insert = extension("PX", 1, "P", "JA>D1 D1>JB");
        check("E5", "A std:t1 B", BASE, insert + "y:A a s:DoState , a:FinalizedState .\n");
        // Coming back to a finalized state is no change of it.
        check("valid", "A std:t1 B", BASE, insert + "y:B a s:DoState , a:FinalizedState .\n");
        String x = Models.spec("A std:t1 B", inX(insert) + "x:A a a:GeneralAbstractState , a:FinalizedState .\n");
        VerificationReport r = Models.verify(x, Models.impl(BASE, ""));
        assertTrue(r.findings(Severity.SPECIFICATION_ERROR).stream().anyMatch(f -> f.rule().equals("E5")), r.toString());
    }

    @Test
    void newMessages() {
        String layer = extension("PX", 1, "P", "JA>D1 D1>JB") + MESSAGES;
        String added = "y:LPX s:contains y:E1 . y:E1 a s:MessageExchange ; s:hasSender y:PX ; s:hasReceiver y:Z ; s:hasMessageType y:N .\n";
        String old = "y:Y s:contains y:E0 . y:E0 a s:MessageExchange ; s:hasSender y:P ; s:hasReceiver y:Q ; s:hasMessageType y:M .\n";
        check("valid", "A std:t1 B", BASE, layer + added + old);
        check("E5", "A std:t1 B", BASE, layer + added + old + "y:P a a:FinalizedSubject .\n");
        check("E5", "A std:t1 B", BASE, layer + added + old + "y:Z a a:FinalizedSubject .\n");
        String closed = old.replace("a s:MessageExchange", "a a:FinalizedMessageExchange");
        check("valid", "A std:t1 B", BASE, layer + added + closed);
        check("E5", "A std:t1 B", BASE, layer + added.replace("y:Z", "y:Q") + closed);
        // The same message again is nothing new.
        check("valid", "A std:t1 B", BASE, layer + added.replace("y:Z", "y:Q").replace("y:N", "y:M") + closed);
        // What X demands may come from the extension: P sends N to Z.
        String x = Models.spec("A std:t1 B", "") + "x:Z a s:InterfaceSubject . x:N a s:MessageSpecification . x:X s:contains x:Z , x:N , x:E .\n"
                + "x:E a s:MessageExchange ; s:hasSender x:P ; s:hasReceiver x:Z ; s:hasMessageType x:N .\n";
        String links = "y:Z a:implements x:Z . y:N a:implements x:N .\n";
        assertEquals("valid", broken(Models.verify(x, Models.impl(BASE, layer + added + links))));
        assertEquals("S2", broken(Models.verify(x, Models.impl(BASE, layer + links))));
    }

    @Test
    void whatCannotBeCombined() {
        for (String extra : Stream.of(extension("PX", 1, "Missing", "JA>D1 D1>JB"), extension("PX", 1, "P", "JA>D1 D1>JMissing"),
                extension("PX", 1, "PX", "JA>D1 D1>JB")).toList()) {
            VerificationReport r = verify("A std:t1 B", BASE, extra);
            assertEquals("not fully checked", broken(r), r.toString());
        }
    }

    /** Guards and macros of the subject still belong to it. */
    @Test
    void withGuardsAndMacros() {
        String insert = extension("PX", 1, "P", "JA>D1 D1>JB");
        check("B7", "A std:t1 B", BASE, insert + Models.implGuard("G", "G1>GK", "D1"));
        check("valid", "A std:t1 B", BASE, insert + Models.implGuard("G", "G1>R", "D1"));
        check("valid", "A std:t1 B", BASE, insert + Models.implMacro("M", "D8>R") + Models.calls("D1", "M"));
    }
}
