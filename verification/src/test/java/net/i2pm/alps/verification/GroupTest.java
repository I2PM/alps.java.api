package net.i2pm.alps.verification;

import org.junit.jupiter.api.Test;

import static net.i2pm.alps.verification.SubjectRulesTest.check;

/** Subject groups and system interfaces: rule S9 of the design document. */
class GroupTest {

    private static String in(String p, String group, String... members) {
        StringBuilder sb = new StringBuilder();
        for (String m : members) sb.append("%1$s:%2$s s:contains %1$s:%3$s .\n".formatted(p, group, m));
        return sb.toString();
    }

    private static String restriction(String one, String other) {
        return "x:R a a:CommunicationRestriction ; s:hasCorrespondent x:%s , x:%s . x:X s:contains x:R .\n".formatted(one, other);
    }

    private static String same(String... messages) {
        StringBuilder sb = new StringBuilder();
        for (String m : messages) sb.append("y:%1$s a:implements x:%1$s .\n".formatted(m));
        return sb.toString();
    }

    /** Fig. 17 of the paper: Specification Model C with the Basic Process Model I and the Extended Model II. */
    @Test
    void figure17() {
        String c = "Customer:abs Company:abs Service:sys Contractor:iface Customer>Company:Order Company>Customer:Contract"
                + " Company>Contractor:Transport Service>Customer:Delivery";
        String inside = in("x", "Service", "Contractor");
        String messages = same("Order", "Contract", "Transport", "Delivery");
        check("valid", c, inside, "Customer:full=Customer Company:full=Company Contractor:iface=Contractor Customer>Company:Order"
                + " Company>Customer:Contract Company>Contractor:Transport Contractor>Customer:Delivery", messages);
        String two = "Final:iface=Customer Customer:iface=Company Handling:full=Contractor Pool:full=Service"
                + " Customer>Handling:Transport Handling>Pool:Request Pool>Handling:Assignment";
        String some = same("Transport", "Delivery") + "y:Y s:contains y:Delivery . y:Delivery a s:MessageSpecification .";
        check("valid", c, inside, two + " Handling>Final:Delivery", some);
        check("valid", c, inside, two + " Pool>Final:Delivery", some);
        check("S2", c, inside, two, some);
    }

    /** The upper half of Fig. 17: Model B describes Model A in more detail, and Model C describes Model B. */
    @Test
    void figure17Specifications() {
        String channel = "%1$s:Ch a a:CommunicationChannel ; s:hasCorrespondent %1$s:Orders , %1$s:Service . %1$s:%2$s s:contains %1$s:Ch .\n";
        String b = "Orders:sys Customer:iface Company:iface Service:sys";
        String c = "Customer:abs=Customer Company:abs=Company Service:sys=Service Contractor:iface Customer>Company:Order"
                + " Company>Customer:Contract Company>Contractor:Transport Contractor>Customer:Delivery";
        check("valid", "Orders:sys Service:sys", channel.formatted("x", "X"),
                "Orders:sys=Orders Customer:iface Company:iface Service:sys=Service",
                in("y", "Orders", "Customer", "Company") + channel.formatted("y", "Y"));
        String inside = in("x", "Orders", "Customer", "Company");
        check("valid", b, inside + channel.formatted("x", "X"), c, in("y", "Service", "Contractor"));
        // Model C must not contradict Model B.
        check("S6", b, inside + restriction("Orders", "Service"), c, in("y", "Service", "Contractor"));
    }

    @Test
    void anEmptyOneIsImplementedTogether() {
        for (String type : new String[] {"sys", "group"}) {
            String x = "A:full S:" + type + " A>S:Order S>A:Reply";
            String y = "A:full=A P:full=S Q:full=S A>P:Order P>Q:Internal";
            check("valid", x, "", y + " Q>A:Reply", same("Order", "Reply"));
            check("S2", x, "", y, same("Order") + "y:Reply a:implements x:Reply .");
            // A single interface subject, as for every other interface subject.
            check("valid", x, "", "A:full=A P:iface=S A>P:Order P>A:Reply", same("Order", "Reply"));
        }
    }

    @Test
    void oneMemberIsEnough() {
        String x = "A:full G:group B:full C:full A>G:Order G>A:Reply";
        String in = in("x", "G", "B", "C");
        String y = "A:full=A B:full=B C:full=C ";
        String same = same("Order", "Reply");
        check("valid", x, in, y + "A>B:Order B>A:Reply", same);
        check("valid", x, in, y + "A>B:Order C>A:Reply", same);
        check("valid", x, in, y + "A>B:Order A>C:Order B>A:Reply C>A:Reply", same);
        check("S2", x, in, y + "A>B:Order", same);
        // Sent to somebody outside the group.
        check("S2", x, in, y + "D:full A>D:Order B>A:Reply", same);
        // The same group again, with or without a link.
        check("valid", x, in, y + "G:group=G A>G:Order G>A:Reply", in("y", "G", "B", "C") + same);
        check("valid", x, in, y + "G:group A>G:Order G>A:Reply", in("y", "G", "B", "C") + same);
        // Groups in groups.
        check("valid", x + " H:group", in("x", "G", "H") + in("x", "H", "B", "C"), y + "A>B:Order C>A:Reply", same);
    }

    @Test
    void theGroupItselfIsNotNeeded() {
        String x = "A:full G:group B:full C:full A>B:Order";
        check("valid", x, in("x", "G", "B", "C"), "A:full=A B:full=B C:full=C A>B:Order", same("Order"));
        // Its content is needed like any other subject.
        check("M6", x, in("x", "G", "B", "C"), "A:full=A C:full=C A>C:Order", same("Order"));
    }

    @Test
    void aGroupOfYCountsForEverySubjectInIt() {
        String x = "A:full B:full C:full A>B:Order";
        for (String type : new String[] {"sys", "group"}) {
            String member = type.equals("sys") ? "iface" : "full";
            String y = "A:full=A G:" + type + " B:" + member + "=B C:" + member + "=C A>G:Order";
            String yExtra = in("y", "G", "B", "C") + same("Order");
            check("valid", x, "", y, yExtra);
            check("S6", x, restriction("A", "C"), y, yExtra);
            check("valid", x, restriction("B", "C"), y, yExtra);
        }
        // The message also reaches a finalized subject.
        check("S5", "A:full B:full C:full,final A>B:Order", "", "A:full=A G:group B:full=B C:full=C A>G:Order",
                in("y", "G", "B", "C") + same("Order"));
    }

    @Test
    void restrictionsOfGroups() {
        String x = "A:abs G:group B:abs C:abs";
        String extra = in("x", "G", "B", "C") + restriction("A", "G");
        check("S6", x, extra, "A:full=A B:full=B C:full=C A>C:Order", "");
        check("valid", x, extra, "A:full=A B:full=B C:full=C B>C:Order", "");
        check("S7", x, extra, "A:full=A,B C:full=C", "");
    }

    /** One subject sends to the group and is also in it: then another one of the group must receive the message. */
    @Test
    void mergedWithAMember() {
        String x = "A:abs G:group B:abs C:abs A>G:Order";
        String in = in("x", "G", "B", "C");
        check("valid", x, in, "P:full=A,B C:full=C P>C:Order", same("Order"));
        check("S2", x, in, "P:full=A,B C:full=C", "y:Order a s:MessageSpecification ; a:implements x:Order . y:Y s:contains y:Order .");
        check("valid", x + ":abstract", in, "P:full=A,B C:full=C", "");
    }

    @Test
    void additionalSubjects() {
        String y = "B:full=B D:full=G";
        check("valid", "G:group B:full", in("x", "G", "B"), y, "");
        check("S9", "G:group,final B:full", in("x", "G", "B"), y, "");
        check("valid", "G:group,final B:full", in("x", "G", "B"), "B:full=B D:full", "");
        check("S9", "G:group,final B:full", in("x", "G", "B"), "B:full=B D:full G:group=G", in("y", "G", "B", "D"));
        // Nothing is said about the content of an empty one.
        check("valid", "G:group,final", "", "B:full=G D:full=G", "");
    }

    @Test
    void implementedByAGroup() {
        check("valid", "A:full B:abs A>B:Order", "", "A:full=A G:group=B P:full Q:full A>P:Order P>Q:More",
                in("y", "G", "P", "Q") + same("Order"));
        check("S2", "A:full B:abs A>B:Order", "", "A:full=A G:group=B P:full Q:full P>Q:More",
                in("y", "G", "P", "Q") + "y:Order a s:MessageSpecification ; a:implements x:Order . y:Y s:contains y:Order .");
    }

    @Test
    void aSystemInterfaceOnlyContainsInterfaceSubjects() {
        check("not fully checked", "S:sys B:full", in("x", "S", "B"), "B:full=B", "");
        check("S9", "B:full", "", "S:sys B:full=B", in("y", "S", "B"));
        check("valid", "S:sys B:iface", in("x", "S", "B"), "B:full=B", "");
        check("valid", "S:group B:full", in("x", "S", "B"), "B:full=B", "");
    }

    /** An interface subject says nothing about its inside, so several subjects may share its work. A normal one does not. */
    @Test
    void anInterfaceSubjectMayBeSplitUp() {
        String messages = " A>S:Order S>A:Reply";
        String y = "A:full=A P:full=S Q:full=S A>P:Order P>Q:Internal Q>A:Reply";
        check("valid", "A:full S:iface" + messages, "", y, same("Order", "Reply"));
        check("valid", "A:full S:iface,final" + messages, "", y, same("Order", "Reply"));
        check("S5", "A:full S:iface,final" + messages, "", y + " Q>Z:Internal Z:full", same("Order", "Reply"));
        check("S2", "A:full S:iface" + messages, "", "A:full=A P:full=S Q:full=S A>P:Order P>Q:Internal",
                same("Order") + "y:Reply a s:MessageSpecification ; a:implements x:Reply . y:Y s:contains y:Reply .");
        // Both parts must keep away from whom X forbids.
        check("S6", "A:full S:iface B:iface" + messages, restriction("S", "B"), y + " B:iface=B Q>B:Internal", same("Order", "Reply"));
        // An abstract subject may be split up too, a normal one may not.
        check("valid", "A:full S:abs" + messages, "", y, same("Order", "Reply"));
        check("S2", "A:full S:full" + messages, "", y, same("Order", "Reply"));
        String group = "A:full=A G:group=S P:full Q:full A>P:Order P>Q:Internal Q>A:Reply";
        check("valid", "A:full S:iface" + messages, "", group, in("y", "G", "P", "Q") + same("Order", "Reply"));
        check("valid", "A:full S:abs" + messages, "", group, in("y", "G", "P", "Q") + same("Order", "Reply"));
        check("S10", "A:full S:full" + messages, "", group, in("y", "G", "P", "Q") + same("Order", "Reply"));
    }

    /** An abstract subject with a behavior: S1 sends the order, S2 is what follows. */
    @Test
    void anAbstractBehaviorMayBeSplitUp() {
        String x = "A:abs,start B:full A>B:Order";
        String xExtra = sends("x", "A", "B", false);
        String y = "P:full=A Q:full=A B:full=B P>B:Order P>Q:Done";
        String p = sends("y", "P", "B", false) + "y:S1 a:implements x:S1 . y:T1 a:implements x:T1 .\n" + same("Order");
        String q = """
                y:Q s:containsBehavior y:QB . y:Y s:contains y:QB .
                y:QB a s:SubjectBaseBehavior ; s:contains y:Q1 , y:Q2 , y:QT .
                y:Q1 a s:ReceiveState , s:InitialStateOfBehavior . y:Q2 a s:DoState , s:EndState ; a:implements x:S2 .
                y:QT a s:ReceiveTransition ; s:hasSourceState y:Q1 ; s:hasTargetState y:Q2 ; s:hasTransitionCondition y:QC .
                y:QC a s:ReceiveTransitionCondition ; s:requiresReceptionOfMessage y:Done ; s:requiresMessageSentFrom y:P .
                """;
        // Nobody tells the second part that the order was sent.
        check("B7", x, xExtra, y, p + q);
        // The other part belongs to somebody else.
        check("not fully checked", x, xExtra, "P:full=A Q:iface=A B:full=B P>B:Order", p);
        // Without the second part it is simply missing.
        check("M2", x, xExtra, "P:full=A B:full=B P>B:Order", p);
        // Two complete implementations are not split up: each is checked on its own.
        String copy = sends("y", "Q", "B", true);
        for (String id : new String[] {"SB", "S1", "S2", "T1", "C1"}) copy = copy.replace("y:" + id, "y:Q" + id);
        String both = sends("y", "P", "B", true) + copy + same("Order");
        check("valid", x, xExtra, "P:full=A Q:full=A B:full=B P>B:Order Q>B:Order", both);
        check("S2", x, xExtra, "P:full=A Q:full=A B:full=B P>B:Order", both);
    }

    // ---------------------------------------------------------------- behaviors

    /** A subject that sends one message to {@code partner} and ends. */
    private static String sends(String p, String subject, String partner, boolean links) {
        String s = """
                P:S s:containsBehavior P:SB . P:X_ s:contains P:SB .
                P:SB a s:SubjectBaseBehavior ; s:contains P:S1 , P:S2 , P:T1 .
                P:S1 a s:SendState , s:InitialStateOfBehavior .
                P:S2 a s:DoState , s:EndState .
                P:T1 a s:SendTransition ; s:hasSourceState P:S1 ; s:hasTargetState P:S2 ; s:hasTransitionCondition P:C1 .
                P:C1 a s:SendTransitionCondition ; s:requiresSendingOfMessage P:Order ; s:requiresMessageSentTo P:TO .
                """.replace("P:TO", p + ":" + partner).replace("P:S s:", p + ":" + subject + " s:")
                .replace("P:X_", p + ":" + p.toUpperCase()).replace("P:", p + ":");
        return links ? s + "y:S1 a:implements x:S1 . y:S2 a:implements x:S2 . y:T1 a:implements x:T1 .\n" : s;
    }

    @Test
    void behaviorsWithGroupsAsPartner() {
        String x = "A:full G:group B:full C:full A>G:Order";
        String xExtra = in("x", "G", "B", "C") + sends("x", "A", "G", false);
        String y = "A:full=A G:group=G B:full=B C:full=C D:full A>B:Order A>G:Order A>D:Order";
        String yExtra = in("y", "G", "B", "C") + same("Order");
        check("valid", x, xExtra, y, yExtra + sends("y", "A", "G", true));
        check("valid", x, xExtra, y, yExtra + sends("y", "A", "B", true));
        check("B4", x, xExtra, y, yExtra + sends("y", "A", "D", true));
        // X names one subject, Y its group.
        String one = in("x", "G", "B", "C") + sends("x", "A", "B", false);
        check("valid", "A:full G:group B:full C:full A>B:Order", one, y, yExtra + sends("y", "A", "G", true));
        check("B4", "A:full G:group B:full C:full A>B:Order", one, y, yExtra + sends("y", "A", "C", true));
    }
}
