package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;
import org.junit.jupiter.api.Test;

import static net.i2pm.alps.verification.BehaviorRulesTest.broken;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The examples of sections 2 to 4 of the design document. */
class SubjectRulesTest {

    /**
     * A model from lines: {@code Name:type[,type]} is a subject ({@code =X1,X2} adds what it implements), and
     * {@code A>B:Message[:type]} is an exchange. Names are the same in both models, with the prefix x or y.
     */
    static String model(String p, String lines, String extra) {
        StringBuilder sb = new StringBuilder();
        StringBuilder contents = new StringBuilder(p + ":L");
        int count = 0;
        for (String line : lines.strip().split("\\s+")) {
            String id;
            if (line.contains(">")) {
                String[] part = line.split("[>:]");
                id = "E" + count++;
                sb.append("%1$s:%2$s a %6$s ; s:hasSender %1$s:%3$s ; s:hasReceiver %1$s:%4$s ; s:hasMessageType %1$s:%5$s .\n"
                        .formatted(p, id, part[0], part[1], part[2], part.length > 3 ? type(part[3]) : "s:MessageExchange"));
                sb.append("%s:%s a s:MessageSpecification .\n".formatted(p, part[2]));
                contents.append(" , %s:%s".formatted(p, part[2]));
            } else {
                String[] part = line.split("[:=]");
                id = part[0];
                for (String t : part[1].split(",")) sb.append("%s:%s a %s .\n".formatted(p, id, type(t)));
                if (part.length > 2) {
                    for (String x : part[2].split(",")) sb.append("%s:%s a:implements x:%s .\n".formatted(p, id, x));
                }
            }
            contents.append(" , %s:%s".formatted(p, id));
        }
        return "%1$s:%2$s a s:PASSProcessModel ; s:contains %3$s .\n%1$s:L a a:ModelLayer .\n"
                .formatted(p, p.toUpperCase(), contents) + sb + extra;
    }

    private static String type(String t) {
        return switch (t) {
            case "full" -> "s:FullySpecifiedSubject";
            case "abs" -> "a:AbstractSubject";
            case "iface" -> "s:InterfaceSubject";
            case "multi" -> "s:MultiSubject";
            case "single" -> "s:SingleSubject";
            case "final" -> "a:FinalizedSubject";
            case "start" -> "s:StartSubject";
            case "group" -> "a:SubjectGroup";
            case "sys" -> "a:SystemInterfaceSubject";
            case "abstract" -> "a:AbstractMessageExchange";
            case "finalized" -> "a:FinalizedMessageExchange";
            default -> throw new IllegalArgumentException(t);
        };
    }

    private static VerificationReport verify(String x, String xExtra, String y, String yExtra, Mode mode) {
        return Models.verify(model("x", x, xExtra), model("y", y, yExtra), mode);
    }

    static void check(String expected, String x, String y) {
        check(expected, x, "", y, "");
    }

    static void check(String expected, String x, String xExtra, String y, String yExtra) {
        VerificationReport report = verify(x, xExtra, y, yExtra, Mode.OPEN_WORLD);
        assertEquals(expected, broken(report), report.toString());
    }

    private static final String SAME_ORDER = "y:Order rdfs:subClassOf x:Order .";

    @Test
    void linksAreExplicit() {
        check("valid", "Customer:full", "King:full=Customer");
        check("M1", "Customer:full", "Customer:full");
    }

    @Test
    void linksToTheWrongSort() {
        check("M5", "Customer:full Order:full Customer>Order:Msg", "",
                "King:full=Customer O:full=Order King>O:Msg", "y:Msg rdfs:subClassOf x:Msg . y:Msg a:implements x:Order .");
    }

    @Test
    void unknownLinksDependOnTheMode() {
        String y = "King:full=Customer,Missing";
        VerificationReport open = verify("Customer:full", "", y, "y:King a:implements <http://other.org/z#Z> .", Mode.OPEN_WORLD);
        assertEquals("valid", broken(open));
        assertEquals(2, open.findings(Severity.WARNING).size(), open.toString());
        VerificationReport strict = verify("Customer:full", "", y, "y:King a:implements <http://other.org/z#Z> .", Mode.STRICT);
        assertEquals("M5", broken(strict));
        assertEquals(2, strict.findings(Severity.ERROR).size(), strict.toString());
    }

    /** M6: subjects connected to one whose behavior is described must exist, others need not. */
    @Test
    void partialImplementation() {
        String x = "Customer:full Company:full Supplier:full Customer>Company:Order Company>Supplier:Contract";
        check("valid", x, "", "King:full=Customer Shop:iface=Company King>Shop:Order", SAME_ORDER);
        check("M6", x, "", "King:iface=Customer Shop:full=Company King>Shop:Order", SAME_ORDER);
        check("S2", x, "", "King:iface=Customer Shop:full=Company Sup:iface=Supplier King>Shop:Order", SAME_ORDER);
        check("valid", x, "", "King:iface=Customer Shop:iface=Company Sup:iface=Supplier", "");
    }

    @Test
    void messages() {
        String x = "A:full B:full A>B:Request";
        String y = "P:full=A Q:full=B P>Q:Command";
        check("valid", x, "", y, "y:Command rdfs:subClassOf x:Request .");
        check("valid", x, "", y, "y:Command rdfs:subClassOf y:Middle . y:Middle a s:MessageSpecification ; rdfs:subClassOf x:Request .");
        check("S2", x, "", y, "");
        check("S2", x, "", "P:full=A Q:full=B Q>P:Command", "y:Command rdfs:subClassOf x:Request .");
        // Inheritance stated on the payload definitions, the way data types have it.
        check("valid", x, "x:Request s:containsPayloadDescription x:PR . x:PR a s:PayloadDataObjectDefinition .", y,
                "y:Command s:containsPayloadDescription y:PC . y:PC a s:PayloadDataObjectDefinition ; "
                        + "rdfs:subClassOf s:PayloadDataObjectDefinition , x:PR .");
    }

    @Test
    void aMessageHasOneParent() {
        String x = "A:full B:full A>B:Request A>B:Notice";
        check("N2", x, "", "P:full=A Q:full=B P>Q:Command", "y:Command rdfs:subClassOf x:Request , x:Notice .");
        // A chain is no diamond, also if the indirect parent is stated as well.
        check("valid", "A:full B:full A>B:Request", "x:General a s:MessageSpecification . x:Request rdfs:subClassOf x:General .",
                "P:full=A Q:full=B P>Q:Command", "y:Command rdfs:subClassOf x:Request , x:General .");
    }

    /** A message whose parent is in neither model may stand for the missing one. */
    @Test
    void unknownParentMessage() {
        String x = "A:full B:full A>B:Request";
        String y = "P:full=A Q:full=B P>Q:Command";
        String extra = "y:Command rdfs:subClassOf <http://other.org/z#Command> .";
        assertEquals("not fully checked", broken(verify(x, "", y, extra, Mode.OPEN_WORLD)));
        assertEquals("S2", broken(verify(x, "", y, extra, Mode.STRICT)));
    }

    /** The normal case: a message of Y implements the one of X. */
    @Test
    void messagesThatImplementOthers() {
        String x = "A:full B:full A>B:Request";
        String y = "P:full=A Q:full=B P>Q:Command";
        check("valid", x, "", y, "y:Command a:implements x:Request .");
        // A sub-class of a message that implements it, also over several steps.
        String middle = "y:Middle a s:MessageSpecification ; a:implements x:Request . y:Y s:contains y:Middle .";
        check("valid", x, "", y, "y:Command rdfs:subClassOf y:Middle . " + middle);
        check("valid", x, "", y, "y:Command rdfs:subClassOf y:Low . y:Low a s:MessageSpecification ; rdfs:subClassOf y:Middle . " + middle);
        // It implements a message that X itself calls a special kind of the wanted one.
        String express = "x:Express a s:MessageSpecification ; rdfs:subClassOf x:Request . x:X s:contains x:Express .";
        check("valid", x, express, y, "y:Command a:implements x:Express .");
        // The other way round, the general message does not stand for the special one.
        check("S2", "A:full B:full A>B:Express", "x:Request a s:MessageSpecification . x:X s:contains x:Request . x:Express rdfs:subClassOf x:Request .",
                y, "y:Command a:implements x:Request .");
        check("S2", x, "x:Notice a s:MessageSpecification . x:X s:contains x:Notice .", y, "y:Command a:implements x:Notice .");
        // One message for two messages of X is no diamond.
        check("valid", "A:full B:full A>B:Request A>B:Notice", "", y, "y:Command a:implements x:Request , x:Notice .");
        // Nothing additional for a finalized exchange.
        check("valid", "A:full B:full A>B:Request:finalized", "", y, "y:Command a:implements x:Request .");
        check("S4", "A:full B:full A>B:Request:finalized", "", y + " P>Q:More", "y:Command a:implements x:Request .");
    }

    @Test
    void messageLinksToElsewhere() {
        String x = "A:full B:full A>B:Request";
        String y = "P:full=A Q:full=B P>Q:Command";
        // Also a message of another specification: fine, but unknown.
        String both = "y:Command a:implements x:Request , <http://other.org/z#Z> .";
        assertEquals("valid", broken(verify(x, "", y, both, Mode.OPEN_WORLD)));
        assertEquals("M5", broken(verify(x, "", y, both, Mode.STRICT)));
        // Only of the other specification: then the one of X is missing.
        check("S2", x, "", y, "y:Command a:implements <http://other.org/z#Z> .");
        check("M5 S2", x, "", y, "y:Command a:implements x:A .");
    }

    /** The way Visio writes it: messages are classes too, and a parent from another model is a stub outside of the model. */
    @Test
    void messagesAsVisioWritesThem() {
        String owl = "@prefix owl: <http://www.w3.org/2002/07/owl#> .\n";
        String x = "A:full B:full A>B:Request";
        String y = "P:full=A Q:full=B P>Q:Command";
        String stub = " a owl:NamedIndividual , owl:Class , s:MessageSpecification ; s:hasModelComponentLabel \"Parent\"@en ;"
                + " s:containsPayloadDescription %1$sPR . %1$sPR a s:PayloadDataObjectDefinition .\n";
        String child = owl + "y:Command a owl:NamedIndividual , owl:Class ; rdfs:subClassOf %s ; s:containsPayloadDescription y:PC ."
                + " y:PC a owl:Class , s:PayloadDataObjectDefinition ; rdfs:subClassOf %sPR .\n";
        check("valid", x, "", y, child.formatted("x:Request", "x:") + "x:Request" + stub.formatted("x:"));
        // The parent is on another layer, and only that one has the parent in X.
        check("valid", x, "", y, child.formatted("y:Middle", "y:") + "y:L2 a a:ModelLayer ; s:contains y:Middle . y:Y s:contains y:L2 ."
                + " y:Middle a owl:Class , s:MessageSpecification ; rdfs:subClassOf x:Request . x:Request" + stub.formatted("x:"));
        // A stub does not count as a message that Y exchanges.
        check("S2", x, "", y, owl + "x:Request" + stub.formatted("x:"));
        // The stub of a third model says nothing about the parents of that message.
        String z = "@prefix z: <http://other.org/z#> .\n" + child.formatted("z:Command", "z:") + "z:Command" + stub.formatted("z:");
        assertEquals("not fully checked", broken(verify(x, "", y, z, Mode.OPEN_WORLD)));
        assertEquals("S2", broken(verify(x, "", y, z, Mode.STRICT)));
    }

    @Test
    void subjectTypes() {
        check("valid", "A:iface", "P:full=A");
        check("valid", "A:abs", "P:abs=A");
        check("S1", "A:full", "P:abs=A");
        check("valid", "A:full,multi", "P:full,multi=A");
        check("S1", "A:full,multi", "P:full,single=A");
        check("S1", "A:full,single", "P:full,multi=A");
        check("S1", "A:full", "x:A s:hasMaximumSubjectInstanceRestriction 1 .", "P:full=A", "y:P s:hasMaximumSubjectInstanceRestriction 3 .");
    }

    @Test
    void startSubject() {
        String behavior = "y:P s:containsBaseBehavior y:PB . y:PB a s:SubjectBaseBehavior ; s:hasInitialState y:S ; s:contains y:S . y:S a ";
        check("valid", "A:full,start", "", "P:full=A", behavior + "s:DoState .");
        check("S1", "A:full,start", "", "P:full=A", behavior + "s:ReceiveState .");
    }

    @Test
    void standardExchange() {
        String x = "Customer:abs Company:abs Customer>Company:Order";
        check("valid", x, "", "K:full=Customer C:full=Company K>C:Order K>C:Reminder", SAME_ORDER);
        check("S2", x, "", "K:full=Customer C:full=Company K>C:Reminder", "");
        check("S7", x, "", "K:full=Customer,Company", "");
    }

    @Test
    void abstractExchangeAllowsMerging() {
        String x = "Checker:abs Approver:abs Checker>Approver:Result:abstract";
        check("valid", x, "Clerk:full=Checker,Approver");
        check("S3", x, "C:full=Checker A:full=Approver");
    }

    @Test
    void finalizedExchange() {
        String x = "Customer:full Company:full Customer>Company:Order:finalized";
        check("valid", x, "", "K:full=Customer C:full=Company K>C:Order", SAME_ORDER);
        check("S4", x, "", "K:full=Customer C:full=Company K>C:Order K>C:Reminder", SAME_ORDER);
        check("valid", x, "", "K:full=Customer C:full=Company K>C:Order C>K:Bill", SAME_ORDER);
    }

    @Test
    void finalizedSubject() {
        String x = "Customer:full Company:full,final Customer>Company:Order";
        check("valid", x, "", "K:full=Customer C:full=Company K>C:Order", SAME_ORDER);
        check("S5", x, "", "K:full=Customer C:full=Company N:full K>C:Order C>N:News", SAME_ORDER);
        check("S5", "A:abs,final B:abs", "P:full=A,B");
    }

    private static final String RESTRICTION = "x:L s:contains x:R . x:R a a:CommunicationRestriction ; s:hasCorrespondent x:Applicant , x:Reviewer .";

    @Test
    void communicationRestriction() {
        String x = "Applicant:abs Reviewer:abs";
        check("valid", x, RESTRICTION, "A:full=Applicant R:full=Reviewer O:full A>O:Paper O>R:Paper", "");
        check("S6", x, RESTRICTION, "A:full=Applicant R:full=Reviewer A>R:Paper", "");
        check("S6", x, RESTRICTION, "A:full=Applicant R:full=Reviewer R>A:Paper", "");
        check("S7", x, RESTRICTION, "A:full=Applicant,Reviewer", "");
    }

    @Test
    void contradictionInTheSpecification() {
        check("not fully checked", "Applicant:abs Reviewer:abs", RESTRICTION
                + " x:L s:contains x:C . x:C a a:BiDirectionalCommunicationChannel ; s:hasCorrespondent x:Applicant , x:Reviewer .",
                "A:full=Applicant R:full=Reviewer", "");
    }

    @Test
    void merging() {
        check("valid", "A:abs B:iface", "P:full=A,B");
        check("S7", "A:abs B:full", "P:full=A,B");
        // A multi-subject may be merged with a single subject; the result is a single subject.
        check("valid", "A:abs,multi B:abs,single", "P:full,single=A,B");
        check("S1", "A:abs,multi B:abs,single", "P:full,multi=A,B");
    }

    @Test
    void channelIsOnlyAdvice() {
        VerificationReport report = verify("A:abs B:abs", "x:L s:contains x:C . x:C a a:CommunicationChannel ; s:hasCorrespondent x:A , x:B .",
                "P:full=A Q:full=B", "", Mode.OPEN_WORLD);
        assertEquals("valid", broken(report));
        assertEquals("S8", report.findings(Severity.NOTE).getFirst().rule());
    }

    /** If two subjects are merged, the states that send and receive the abstract message between them are not needed. */
    @Test
    void messageStatesBetweenMergedSubjects() {
        String x = "Checker:abs Approver:abs Checker>Approver:Result:abstract";
        String xb = """
                x:Checker s:containsBaseBehavior x:B . x:B a s:SubjectBaseBehavior ; s:contains x:Check , x:Send , x:Rest , x:t1 , x:t2 .
                x:Check a a:AbstractDoState . x:Send a a:AbstractSendState . x:Rest a a:AbstractDoState .
                x:t1 a s:DoTransition ; s:hasSourceState x:Check ; s:hasTargetState x:Send .
                x:t2 a s:SendTransition ; s:hasSourceState x:Send ; s:hasTargetState x:Rest ; s:hasTransitionCondition x:c .
                x:c a s:SendTransitionCondition ; s:requiresMessageSentTo x:Approver ; s:requiresSendingOfMessage x:Result .
                """;
        String yb = """
                y:Clerk s:containsBaseBehavior y:B . y:B a s:SubjectBaseBehavior ; s:hasInitialState y:Check ; s:contains y:Check , y:Rest , y:t .
                y:Check a s:DoState ; a:implements x:Check . y:Rest a s:DoState , s:EndState ; a:implements x:Rest .
                y:t a s:DoTransition ; s:hasSourceState y:Check ; s:hasTargetState y:Rest ; a:implements x:t1 .
                """;
        check("valid", x, xb, "Clerk:full=Checker,Approver", yb);
        check("M2 S3", x, xb, "Clerk:full=Checker Boss:full=Approver", yb);
    }

    /** M5: a state may only implement states of the subjects its own subject implements. */
    @Test
    void stateOfAnotherSubject() {
        check("M5", "A:full B:full", "x:B s:containsBaseBehavior x:BB . x:BB a s:SubjectBaseBehavior ; s:contains x:S . x:S a a:GeneralAbstractState .",
                "P:full=A Q:iface=B", "y:P s:containsBaseBehavior y:PB . y:PB a s:SubjectBaseBehavior ; s:hasInitialState y:S ; s:contains y:S . "
                        + "y:S a s:DoState ; a:implements x:S .");
    }

    /** M7: both models in one file; the user names them. */
    @Test
    void bothModelsInOneFile() {
        PassDocument both = Models.load(model("x", "Customer:full Company:full Customer>Company:Order", "")
                + model("y", "K:full=Customer C:full=Company K>C:Order", SAME_ORDER));
        assertTrue(assertThrows(IllegalArgumentException.class, () -> ModelVerifier.choose(both, null)).getMessage().contains("name one"));
        PassProcessModel x = ModelVerifier.choose(both, "http://example.org/x#X");
        PassProcessModel y = ModelVerifier.choose(both, "http://example.org/y#Y");
        assertEquals("valid", broken(Models.verify(x, y, Mode.OPEN_WORLD)));
        assertEquals("M1", broken(Models.verify(y, x, Mode.OPEN_WORLD)));
        assertThrows(IllegalArgumentException.class, () -> ModelVerifier.verify(x, x));
    }

    @Test
    void json() {
        String json = verify("Customer:full", "", "King:full=Customer,Missing", "", Mode.OPEN_WORLD).toJson();
        assertTrue(json.contains("\"result\": \"valid\"") && json.contains("\"severity\": \"warning\""), json);
    }
}
