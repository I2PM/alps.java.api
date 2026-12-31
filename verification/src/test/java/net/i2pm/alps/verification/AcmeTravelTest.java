package net.i2pm.alps.verification;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

import static net.i2pm.alps.verification.BehaviorRulesTest.broken;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * "Acme Travel" from W. van der Aalst and M. Pesic, "DecSerFlow: Towards a Truly Declarative Service Flow Language",
 * section 3: the rules for booking a trip as an abstract model, and a travel agency that implements it. The other tests
 * change the agency so that it breaks one of the rules.
 * <p>
 * Added to the paper: ChooseBookings, CheckItinerary, the two states that wait for an answer, and BookingConcluded. The
 * trigger from CheckItinerary to BookingConcluded says that the card is charged or the failure is reported.
 */
class AcmeTravelTest {

    /** States: name, kind, "once" if they have exactly one implementing state and no loop leads back to them. */
    private static final String RULE_STATES = """
            ReceiveRequest Receive once
            ChooseBookings Do any
            CheckItinerary Do any
            RequestHotel Send any
            RequestFlight Send any
            WaitForHotel Receive any
            WaitForFlight Receive any
            HotelBooked Do any
            HotelFailed Do any
            FlightFailed Do any
            FlightBooked Do any
            Compensate Do once
            NotifyFailure Send once
            ChargeCreditCard Do once
            NotifyBooked Send once
            BookingConcluded Do any
            """;

    /** Transitions: name, kind, from, to, partner:message or "-". */
    private static final String RULES = """
            t1 standard ReceiveRequest Preparation Customer:BookingRequest
            t2 standard ChooseBookings RequestHotel -
            t3 standard ChooseBookings RequestFlight -
            t4 standard RequestHotel WaitForHotel HotelService:HotelRequest
            t5 standard RequestFlight WaitForFlight AirlineService:FlightRequest
            t6 standard WaitForHotel HotelBooked HotelService:HotelConfirmation
            t7 standard WaitForHotel HotelFailed HotelService:HotelRejection
            t8 standard WaitForFlight FlightBooked AirlineService:FlightConfirmation
            t9 standard WaitForFlight FlightFailed AirlineService:FlightRejection
            t10 Precedence HotelFailed Compensate -
            t11 Precedence FlightFailed Compensate -
            t12 Precedence HotelBooked ChargeCreditCard -
            t13 Precedence FlightBooked ChargeCreditCard -
            t14 Precedence Compensate NotifyFailure -
            t15 standard ChargeCreditCard NotifyBooked -
            t16 Precedence NotifyBooked BookingConcluded Customer:BookingConfirmation
            t17 Precedence NotifyFailure BookingConcluded Customer:BookingFailure
            t18 Trigger CheckItinerary BookingConcluded -
            """;

    private static final String GROUPS_AND_RESTRICTORS = """
            x:Preparation a a:GroupState ; s:contains x:ChooseBookings , x:CheckItinerary .
            x:Requests a a:GroupState ; s:contains x:RequestHotel , x:RequestFlight .
            x:r1 a a:FlowRestrictor ; s:hasSourceState x:Compensate ; s:hasTargetState x:Requests .
            x:r2 a a:FlowRestrictor ; s:hasSourceState x:ChargeCreditCard ; s:hasTargetState x:Requests .
            x:r3 a a:FlowRestrictor ; s:hasSourceState x:ChargeCreditCard ; s:hasTargetState x:NotifyFailure ; a:isBiDirectional true .
            """;

    /** States: name, kind, what they implement or "-". Names starting with End are end states. */
    private static final String AGENCY_STATES = """
            Receive Receive ReceiveRequest
            Check Do CheckItinerary
            Choose Do ChooseBookings
            AskHotel Send RequestHotel
            AwaitHotel Receive WaitForHotel
            NoteHotel Do HotelBooked
            NoteMissingHotel Do HotelFailed
            FlightNeededToo Do -
            AskAirline Send RequestFlight
            AwaitAirline Receive WaitForFlight
            NoteFlight Do FlightBooked
            NoteMissingFlight Do FlightFailed
            CancelEverything Do Compensate
            ReportProblem Send NotifyFailure
            ChargeCard Do ChargeCreditCard
            SendDocuments Send NotifyBooked
            End Do BookingConcluded
            """;

    /** Transitions: name, from, to, partner:message or "-", what they implement or "-". */
    private static final String AGENCY = """
            u1 Receive Check Customer:BookingRequest t1
            u2 Choose AskHotel - t2
            u3 Choose AskAirline - t3
            u4 AskHotel AwaitHotel HotelService:HotelRequest t4
            u5 AskAirline AwaitAirline AirlineService:FlightRequest t5
            u6 AwaitHotel NoteHotel HotelService:HotelConfirmation t6
            u7 AwaitHotel NoteMissingHotel HotelService:HotelRejection t7
            u8 AwaitAirline NoteFlight AirlineService:FlightConfirmation t8
            u9 AwaitAirline NoteMissingFlight AirlineService:FlightRejection t9
            u10 NoteMissingHotel CancelEverything - t10
            u11 NoteMissingFlight CancelEverything - t11
            u12 NoteHotel FlightNeededToo - t12
            u13 NoteFlight ChargeCard - t13
            u14 CancelEverything ReportProblem - t14
            u15 ChargeCard SendDocuments - t15
            u16 SendDocuments End Customer:BookingConfirmation t16
            u17 ReportProblem End Customer:BookingFailure t17
            u18 Check Choose - t18
            n1 FlightNeededToo AskAirline - -
            n2 FlightNeededToo ChargeCard - -
            """;

    @Test
    void theAgencyKeepsTheRules() {
        check("valid");
    }

    @Test
    void anAdditionalQuestionIsAllowed() {
        check("valid", "Ask Do -", "n1 FlightNeededToo Ask - -", "q1 Ask AskAirline - -", "q2 Ask ChargeCard - -");
    }

    @Test
    void theRequestIsReceivedTwice() {
        check("B10 B3 B7", "Again Do -", "u15 ChargeCard Again - t15", "q1 Again SendDocuments - -", "q2 Again Receive - -");
    }

    @Test
    void theCardIsChargedTwice() {
        check("B3", "Again Do -", "u15 ChargeCard Again - t15", "q1 Again SendDocuments - -", "q2 Again ChargeCard - -");
    }

    @Test
    void nothingIsRequested() {
        check("B12 B6", "Ask Do -", "u18 Check Ask - t18", "q1 Ask Choose - -", "q2 Ask End - -");
    }

    @Test
    void theHotelIsAskedBeforeTheRequestArrives() {
        check("B4 B7", "First Send RequestHotel", "start First", "q1 First Receive - -");
    }

    @Test
    void theAnswerOfTheHotelIsIgnored() {
        check("B6 B7", "Ask Do -", "u4 AskHotel Ask HotelService:HotelRequest t4", "q1 Ask AwaitHotel - -", "q2 Ask ChargeCard - -");
    }

    @Test
    void cancelledWithoutAFailure() {
        check("B6", "q1 FlightNeededToo CancelEverything - -");
    }

    @Test
    void chargedAfterCancelling() {
        check("B6", "q1 CancelEverything ChargeCard - -");
    }

    @Test
    void aFailureIsReportedWithoutCancelling() {
        check("B6", "q1 NoteMissingHotel ReportProblem - -");
    }

    @Test
    void aNewRequestAfterCancelling() {
        check("B10 B3", "q1 CancelEverything AskAirline - -");
    }

    @Test
    void aNewRequestAfterCharging() {
        check("B10 B3 B7", "q1 ChargeCard AskAirline - -");
    }

    @Test
    void chargedButNotConfirmed() {
        check("B6 B7", "q1 ChargeCard End - -");
    }

    @Test
    void confirmedButNotCharged() {
        check("B7", "q1 FlightNeededToo SendDocuments - -");
    }

    @Test
    void chargedAlthoughAFailureIsReported() {
        check("B10 B6", "Ask Do -", "u17 ReportProblem Ask Customer:BookingFailure t17", "q1 Ask End - -", "q2 Ask ChargeCard - -");
    }

    @Test
    void neitherChargedNorReported() {
        check("B6", "q1 CancelEverything End - -");
    }

    @Test
    void theAgencyGivesUp() {
        check("B5", "EndEarly Do -", "q1 FlightNeededToo EndEarly - -");
    }

    // ---------------------------------------------------------------- building the models

    /** Changes are lines as in the tables above: a new name adds a line, a known one replaces it. "start" names another start. */
    private static void check(String expected, String... changes) {
        VerificationReport report = Models.verify(specification(), agency(changes));
        assertEquals(expected, broken(report), report.toString());
    }

    private static String specification() {
        StringBuilder sb = new StringBuilder(subjects("x:X", "x:", "a:AbstractSubject", false));
        Map<String, String> kinds = new LinkedHashMap<>();
        List<String> contents = new ArrayList<>(List.of("x:Preparation", "x:Requests", "x:r1", "x:r2", "x:r3"));
        for (String[] state : lines(RULE_STATES).values()) {
            kinds.put(state[0], state[1]);
            contents.add("x:" + state[0]);
            sb.append("x:%s a a:Abstract%sState".formatted(state[0], state[1]));
            if (state[0].equals("ReceiveRequest")) sb.append(" , s:InitialStateOfBehavior");
            if (state[0].equals("BookingConcluded")) sb.append(" , s:EndState");
            if (state[2].equals("once")) sb.append(" ; a:implementationLowerBound 1 ; a:implementationUpperBound 1 ; a:cycleAllowed false");
            sb.append(" .\n");
        }
        for (String[] t : lines(RULES).values()) {
            contents.add("x:" + t[0]);
            String kind = kinds.get(t[2]);
            String type = t[1].equals("standard") ? "s:" + kind + "Transition" : "a:" + t[1] + kind + "Transition";
            sb.append(transition("x:", t[0], type, t[2], t[3], kind, t[4])).append(" .\n");
        }
        return sb + GROUPS_AND_RESTRICTORS + behavior("x:", "ReceiveRequest", contents);
    }

    private static String agency(String... changes) {
        Map<String, String[]> states = lines(AGENCY_STATES);
        Map<String, String[]> transitions = lines(AGENCY);
        String start = "Receive";
        for (String change : changes) {
            String[] part = change.split(" ");
            if (part[0].equals("start")) start = part[1];
            else (part.length == 3 ? states : transitions).put(part[0], part);
        }
        StringBuilder sb = new StringBuilder(changes.length == 0 ? "" : "# Changes: " + String.join("; ", changes) + "\n");
        sb.append(subjects("y:Y", "y:", "s:FullySpecifiedSubject", true));
        List<String> contents = new ArrayList<>();
        for (String[] state : states.values()) {
            contents.add("y:" + state[0]);
            sb.append("y:%s a s:%sState".formatted(state[0], state[1]));
            if (state[0].equals(start)) sb.append(" , s:InitialStateOfBehavior");
            if (state[0].startsWith("End")) sb.append(" , s:EndState");
            sb.append(implementing(state[2])).append(" .\n");
        }
        for (String[] t : transitions.values()) {
            contents.add("y:" + t[0]);
            String kind = states.get(t[1])[1];
            sb.append(transition("y:", t[0], "s:" + kind + "Transition", t[1], t[2], kind, t[3])).append(implementing(t[4])).append(" .\n");
        }
        return sb + behavior("y:", start, contents);
    }

    /** The process model with its subjects, messages and message exchanges, which are the same in both models. */
    private static String subjects(String model, String prefix, String agencyType, boolean implementing) {
        StringBuilder sb = new StringBuilder();
        TreeSet<String> contents = new TreeSet<>(List.of(prefix + "Agency"));
        sb.append("%sAgency a %s ; s:containsBaseBehavior %sBehavior%s .\n".formatted(prefix, agencyType, prefix, implementing(implementing ? "Agency" : "-")));
        for (String[] t : lines(RULES).values()) {
            if (t[4].equals("-")) continue;
            String partner = t[4].split(":")[0];
            String message = t[4].split(":")[1];
            boolean sending = lines(RULE_STATES).get(t[2])[1].equals("Send");
            if (contents.add(prefix + partner)) sb.append("%s%s a s:InterfaceSubject%s .\n".formatted(prefix, partner, implementing(implementing ? partner : "-")));
            contents.add(prefix + message);
            contents.add(prefix + message + "Exchange");
            sb.append("%s%s a s:MessageSpecification%s .\n".formatted(prefix, message, implementing(implementing ? message : "-")));
            sb.append("%s%sExchange a s:MessageExchange ; s:hasSender %s ; s:hasReceiver %s ; s:hasMessageType %s .\n".formatted(prefix, message,
                    prefix + (sending ? "Agency" : partner), prefix + (sending ? partner : "Agency"), prefix + message));
        }
        return "%s a s:PASSProcessModel%s ; s:contains %s .\n".formatted(model, implementing(implementing ? "X" : "-"), String.join(" , ", contents)) + sb;
    }

    private static String behavior(String prefix, String start, List<String> contents) {
        return "%sBehavior a s:SubjectBaseBehavior ; s:hasInitialState %s ; s:contains %s .\n".formatted(prefix, prefix + start, String.join(" , ", contents));
    }

    /** Without the end of the statement; the condition stands before it. */
    private static String transition(String prefix, String name, String type, String from, String to, String kind, String partnerAndMessage) {
        String text = "%s%s a %s ; s:hasSourceState %s ; s:hasTargetState %s".formatted(prefix, name, type, prefix + from, prefix + to);
        if (partnerAndMessage.equals("-")) return text;
        String[] part = partnerAndMessage.split(":");
        boolean sending = kind.equals("Send");
        return "%s%sCondition a s:%sTransitionCondition ; s:requiresMessageSent%s %s ; s:requires%sMessage %s .\n".formatted(prefix, name, kind,
                sending ? "To" : "From", prefix + part[0], sending ? "SendingOf" : "ReceptionOf", prefix + part[1])
                + text + " ; s:hasTransitionCondition %s%sCondition".formatted(prefix, name);
    }

    private static String implementing(String name) {
        return name.equals("-") ? "" : " ; a:implements x:" + name;
    }

    private static Map<String, String[]> lines(String table) {
        Map<String, String[]> lines = new LinkedHashMap<>();
        table.lines().map(l -> l.split(" ")).forEach(l -> lines.put(l[0], l));
        return lines;
    }
}
