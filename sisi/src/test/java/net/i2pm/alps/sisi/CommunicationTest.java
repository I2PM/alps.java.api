package net.i2pm.alps.sisi;

import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Waiting times for messages, from the other subjects' paths. Values worked out by hand. */
class CommunicationTest {

    static final String DAY_TIME = "http://www.w3.org/2001/XMLSchema#dayTimeDuration";
    static final String DOUBLE = "http://www.w3.org/2001/XMLSchema#double";
    static final double EPS = 1e-6;

    PassDocument doc;
    PassProcessModel model;
    ModelLayer layer;
    Subject customer;
    Subject shop;
    MessageSpecification order;
    MessageSpecification answer;
    SubjectBehavior c;
    SubjectBehavior s;

    @BeforeEach
    void setUp() {
        doc = PassDocument.create("http://example.org/sisi-communication");
        model = doc.createProcessModel("Model");
        layer = model.createLayer("Layer", ModelLayer.Kind.BASE);
        customer = layer.createSubject("Customer");
        shop = layer.createSubject("Shop");
        order = layer.createMessageSpecification("Order");
        answer = layer.createMessageSpecification("Answer");
        c = customer.createBaseBehavior("SBD_Customer");
        s = shop.createBaseBehavior("SBD_Shop");
    }

    static State state(SubjectBehavior b, String id, State.Kind kind, Duration mean) {
        State st = b.createState(id, kind);
        if (mean != null) st.setValue(SimpleSimData.DURATION_MEAN, mean.toString(), DAY_TIME);
        return st;
    }

    static double hours(Duration d) {
        return d.toNanos() / 3_600_000_000_000d;
    }

    /** Customer: send Order (1 h), wait for Answer, done. Shop: receive Order, process (2 h), send Answer (30 min). */
    void requestAndAnswer() {
        State sendOrder = state(c, "SendOrder", State.Kind.SEND, Duration.ofHours(1));
        State wait = state(c, "WaitForAnswer", State.Kind.RECEIVE, null);
        State done = state(c, "Done", State.Kind.DO, null);
        done.setEndState(true);
        c.createTransition("OrderSent", sendOrder, wait).setMessage(shop, order);
        c.createTransition("AnswerReceived", wait, done).setMessage(shop, answer);

        State receive = state(s, "ReceiveOrder", State.Kind.RECEIVE, null);
        State process = state(s, "Process", State.Kind.DO, Duration.ofHours(2));
        State sendAnswer = state(s, "SendAnswer", State.Kind.SEND, Duration.ofMinutes(30));
        State end = state(s, "End", State.Kind.DO, null);
        end.setEndState(true);
        s.createTransition("OrderReceived", receive, process).setMessage(customer, order);
        s.createTransition("Processed", process, sendAnswer);
        s.createTransition("AnswerSent", sendAnswer, end).setMessage(customer, answer);
    }

    @Test
    void theAnswerTakesTheShopsResponseTime() {
        requestAndAnswer();
        answer.setValue(SimpleSimData.TRANSMISSION_MEAN, "PT1H", DAY_TIME);
        SimulationResult result = SiSi.run(model);
        SubjectResult cust = result.subject("Customer").orElseThrow();
        SubjectResult sh = result.subject("Shop").orElseThrow();

        // the shop answers 2.5 h after receiving the order; the answer takes 1 h to arrive
        assertEquals(3.5, hours(cust.waitingDuration().mean()), EPS, result::report);
        assertEquals(1 + 3.5, hours(cust.activeDuration().mean()), EPS, result::report);
        assertTrue(cust.activeDuration().known(), result::report);

        // the shop is activated by the customer's first send, after the customer's 1 h in SendOrder
        assertEquals(1, hours(sh.waitingUntilActivation().mean()), EPS, result::report);
        assertEquals(2.5, hours(sh.activeDuration().mean()), EPS, result::report);
        assertEquals(1, cust.endStateChances().get("Done"), EPS);
    }

    /**
     * A subject that starts in a receive state which is also an end state (it waits for requests, and may stay):
     * its waiting time until activation must become known. SiSi used to judge only the start's last child path,
     * which here is the stay path, so the subject's time never became known.
     */
    @Test
    void aReceivingStartStateThatIsAlsoAnEndStateGetsKnownTimes() {
        State sendOrder = state(c, "SendOrder", State.Kind.SEND, Duration.ofHours(1));
        State wait = state(c, "WaitForAnswer", State.Kind.RECEIVE, null);
        State done = state(c, "Done", State.Kind.DO, null);
        done.setEndState(true);
        c.createTransition("OrderSent", sendOrder, wait).setMessage(shop, order);
        c.createTransition("AnswerReceived", wait, done).setMessage(shop, answer);

        State receive = state(s, "ReceiveOrder", State.Kind.RECEIVE, null);
        receive.setEndState(true);  // the shop may stay waiting for the next order
        State process = state(s, "Process", State.Kind.DO, Duration.ofHours(2));
        State sendAnswer = state(s, "SendAnswer", State.Kind.SEND, null);
        s.createTransition("OrderReceived", receive, process).setMessage(customer, order);
        s.createTransition("Processed", process, sendAnswer);
        s.createTransition("AnswerSent", sendAnswer, receive).setMessage(customer, answer);

        SimulationResult result = SiSi.run(model);
        SubjectResult sh = result.subject("Shop").orElseThrow();
        assertTrue(sh.waitingUntilActivation().known(), result::report);
        assertEquals(1, hours(sh.waitingUntilActivation().mean()), EPS, result::report);
        assertTrue(sh.activeDuration().known(), result::report);
        assertTrue(result.subject("Customer").orElseThrow().activeDuration().known(), result::report);
    }

    @Test
    void theAnswersChancesComeFromTheShopsChoices() {
        MessageSpecification reject = layer.createMessageSpecification("Reject");
        State sendOrder = state(c, "SendOrder", State.Kind.SEND, null);
        State wait = state(c, "Wait", State.Kind.RECEIVE, null);
        State ok = state(c, "Ok", State.Kind.DO, null);
        State rejected = state(c, "Rejected", State.Kind.DO, null);
        ok.setEndState(true);
        rejected.setEndState(true);
        c.createTransition("OrderSent", sendOrder, wait).setMessage(shop, order);
        c.createTransition("GotAnswer", wait, ok).setMessage(shop, answer);
        c.createTransition("GotReject", wait, rejected).setMessage(shop, reject);

        State receive = state(s, "ReceiveOrder", State.Kind.RECEIVE, null);
        State decide = state(s, "Decide", State.Kind.DO, Duration.ofHours(1));
        State sendAnswer = state(s, "SendAnswer", State.Kind.SEND, null);
        State sendReject = state(s, "SendReject", State.Kind.SEND, null);
        State end1 = state(s, "End1", State.Kind.DO, null);
        State end2 = state(s, "End2", State.Kind.DO, null);
        end1.setEndState(true);
        end2.setEndState(true);
        s.createTransition("OrderReceived", receive, decide).setMessage(customer, order);
        Transition yes = s.createTransition("Yes", decide, sendAnswer);
        Transition no = s.createTransition("No", decide, sendReject);
        yes.setValue(SimpleSimData.CHOICE_CHANCE, "0.6", DOUBLE);
        no.setValue(SimpleSimData.CHOICE_CHANCE, "0.4", DOUBLE);
        s.createTransition("AnswerSent", sendAnswer, end1).setMessage(customer, answer);
        s.createTransition("RejectSent", sendReject, end2).setMessage(customer, reject);

        SimulationResult result = SiSi.run(model);
        SubjectResult cust = result.subject("Customer").orElseThrow();
        assertEquals(0.6, cust.endStateChances().get("Ok"), EPS, result::report);
        assertEquals(0.4, cust.endStateChances().get("Rejected"), EPS, result::report);
        assertEquals(1, hours(cust.activeDuration().mean()), EPS, "either answer comes after the 1 h decision");
    }

    @Test
    void interfaceSubjectsAnswerAsTheirResponseDefinitionSays() {
        Subject external = layer.createSubject("External", Subject.Kind.INTERFACE);
        MessageSpecification request = layer.createMessageSpecification("Request");
        MessageSpecification reply = layer.createMessageSpecification("Reply");
        external.setValue(SubjectRun.INTERFACE_RESPONSES, """
                <responseObjects xmlns=""><responseObject>
                  <inquierySubject>Customer</inquierySubject><inquieryMessage>Request</inquieryMessage>
                  <responseMessage>Reply</responseMessage><responseTimeMean>0.1</responseTimeMean>
                  <responseTimeDeviation>0</responseTimeDeviation><responseTimeMin></responseTimeMin>
                  <responseTimeMax></responseTimeMax><responseChanceValue>1</responseChanceValue>
                </responseObject></responseObjects>""");
        State send = state(c, "SendRequest", State.Kind.SEND, null);
        State wait = state(c, "Wait", State.Kind.RECEIVE, null);
        State done = state(c, "Done", State.Kind.DO, null);
        done.setEndState(true);
        c.createTransition("Sent", send, wait).setMessage(external, request);
        c.createTransition("Replied", wait, done).setMessage(external, reply);
        shop.delete();

        SimulationResult result = SiSi.run(model);
        SubjectResult cust = result.subject("Customer").orElseThrow();
        assertEquals(0.1 * 24, hours(cust.waitingDuration().mean()), EPS, result::report);  // 0.1 day
        assertTrue(cust.activeDuration().known());
    }

    @Test
    void messagesOfTheInteractionThatNoBehaviorUsesAreReported() {
        requestAndAnswer();
        MessageSpecification unused = layer.createMessageSpecification("Complaint");
        layer.createMessageExchange("CustomerComplains", customer, shop, unused);
        SimulationResult result = SiSi.run(model);
        assertTrue(result.findings().stream().anyMatch(f -> f.message().equals(
                "The message > Complaint < is defined to be send in the SID but never send in SBD")), result::report);
        assertTrue(result.findings().stream().anyMatch(f -> f.message().equals(
                "The message > Complaint < is defined to be received in the SID but never received in SBD")), result::report);
    }
}
