package net.i2pm.alps.verification;

import org.junit.jupiter.api.Test;

import static net.i2pm.alps.verification.BehaviorRulesTest.broken;
import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * "The customer is king": an abstract customer process and a king with a butler who implement it. A model from
 * 2016, written in today's vocabulary. As there, the partner of the customer is left open, and so is what follows
 * after the answer: a placeholder says so here, while the transitions of 2016 had no target. Two other things differ: the king's transitions implement the customer's transitions (there they named the
 * message exchanges), and the messages of the transitions stand in transition conditions.
 */
class CustomerKingTest {

    private static final String CUSTOMER = """
            x:X a s:PASSProcessModel ; rdfs:label "Abstract Customer Process" ;
                s:contains x:Customer , x:Somebody , x:Order , x:Confirmation , x:Rejection , x:Ordering , x:Confirming , x:Rejecting .
            x:Customer a a:AbstractSubject ; rdfs:label "Customer" ; s:containsBaseBehavior x:CustomerBehavior .
            x:Somebody a a:SubjectPlaceHolder .
            x:Order a s:MessageSpecification ; rdfs:label "Order" .
            x:Confirmation a s:MessageSpecification ; rdfs:label "Confirmation" .
            x:Rejection a s:MessageSpecification ; rdfs:label "Order Rejection" .
            x:Ordering a s:MessageExchange ; s:hasSender x:Customer ; s:hasReceiver x:Somebody ; s:hasMessageType x:Order .
            x:Confirming a s:MessageExchange ; s:hasSender x:Somebody ; s:hasReceiver x:Customer ; s:hasMessageType x:Confirmation .
            x:Rejecting a s:MessageExchange ; s:hasSender x:Somebody ; s:hasReceiver x:Customer ; s:hasMessageType x:Rejection .
            x:CustomerBehavior a s:SubjectBaseBehavior ; s:hasInitialState x:FillOut ;
                s:contains x:FillOut , x:SendOrder , x:Wait , x:done , x:sendOrder , x:receiveRejection , x:receiveConfirmation .
            x:FillOut a a:AbstractDoState , s:InitialStateOfBehavior ; rdfs:label "Fill out Order Form" .
            x:SendOrder a a:AbstractSendState ; rdfs:label "Send Order" .
            x:Wait a a:AbstractReceiveState ; rdfs:label "Wait for Answer" .
            x:done a a:TriggerDoTransition ; rdfs:label "done" ; s:hasSourceState x:FillOut ; s:hasTargetState x:SendOrder .
            x:sendOrder a s:SendTransition ; s:hasSourceState x:SendOrder ; s:hasTargetState x:Wait ; s:hasTransitionCondition x:c1 .
            x:c1 a s:SendTransitionCondition ; s:requiresMessageSentTo x:Somebody ; s:requiresSendingOfMessage x:Order .
            x:receiveRejection a s:ReceiveTransition ; s:hasSourceState x:Wait ; s:hasTransitionCondition x:c2 .
            x:c2 a s:ReceiveTransitionCondition ; s:requiresMessageSentFrom x:Somebody ; s:requiresReceptionOfMessage x:Rejection .
            x:receiveConfirmation a s:ReceiveTransition ; s:hasSourceState x:Wait ; s:hasTransitionCondition x:c3 .
            x:c3 a s:ReceiveTransitionCondition ; s:requiresMessageSentFrom x:Somebody ; s:requiresReceptionOfMessage x:Confirmation .
            """;

    private static final String KING = """
            y:Y a s:PASSProcessModel ; rdfs:label "Customer Is King" ; a:implements x:X ;
                s:contains y:King , y:Butler , y:Command , y:Acknowledgment , y:Republic , y:Commanding , y:Acknowledging , y:Declaring .
            y:King a s:FullySpecifiedSubject ; rdfs:label "King" ; a:implements x:Customer ; s:containsBaseBehavior y:KingBehavior .
            y:Butler a s:FullySpecifiedSubject ; rdfs:label "Butler" ; s:containsBaseBehavior y:ButlerBehavior .
            y:Command a s:MessageSpecification ; rdfs:label "Command" ; a:implements x:Order .
            y:Acknowledgment a s:MessageSpecification ; rdfs:label "Acknowledgment" ; a:implements x:Confirmation .
            y:Republic a s:MessageSpecification ; rdfs:label "Declaration of the Republic" ; a:implements x:Rejection .
            y:Commanding a s:MessageExchange ; s:hasSender y:King ; s:hasReceiver y:Butler ; s:hasMessageType y:Command .
            y:Acknowledging a s:MessageExchange ; s:hasSender y:Butler ; s:hasReceiver y:King ; s:hasMessageType y:Acknowledgment .
            y:Declaring a s:MessageExchange ; s:hasSender y:Butler ; s:hasReceiver y:King ; s:hasMessageType y:Republic .
            y:KingBehavior a s:SubjectBaseBehavior ; s:hasInitialState y:Decide ; s:contains y:Decide , y:GiveCommand , y:Await ,
                y:GoodTime , y:LoseHead , y:done , y:command , y:receiveAcknowledgment , y:receiveDeclaration .
            y:Decide a s:DoState , s:InitialStateOfBehavior ; rdfs:label "Decide upon something" ; a:implements x:FillOut .
            y:GiveCommand a s:SendState ; rdfs:label "Give Command" ; a:implements x:SendOrder .
            y:Await a s:ReceiveState ; rdfs:label "Wait for fulfillment" ; a:implements x:Wait .
            y:GoodTime a s:DoState , s:EndState ; rdfs:label "It's good to be king" .
            y:LoseHead a s:DoState , s:EndState ; rdfs:label "Lose your head" .
            y:done a s:DoTransition ; s:hasSourceState y:Decide ; s:hasTargetState y:GiveCommand ; a:implements x:done .
            y:command a s:SendTransition ; s:hasSourceState y:GiveCommand ; s:hasTargetState y:Await ; s:hasTransitionCondition y:c1 ; a:implements x:sendOrder .
            y:c1 a s:SendTransitionCondition ; s:requiresMessageSentTo y:Butler ; s:requiresSendingOfMessage y:Command .
            y:receiveAcknowledgment a s:ReceiveTransition ; s:hasSourceState y:Await ; s:hasTargetState y:GoodTime ; s:hasTransitionCondition y:c2 ; a:implements x:receiveConfirmation .
            y:c2 a s:ReceiveTransitionCondition ; s:requiresMessageSentFrom y:Butler ; s:requiresReceptionOfMessage y:Acknowledgment .
            y:receiveDeclaration a s:ReceiveTransition ; s:hasSourceState y:Await ; s:hasTargetState y:LoseHead ; s:hasTransitionCondition y:c3 ; a:implements x:receiveRejection .
            y:c3 a s:ReceiveTransitionCondition ; s:requiresMessageSentFrom y:Butler ; s:requiresReceptionOfMessage y:Republic .
            y:ButlerBehavior a s:SubjectBaseBehavior ; s:hasInitialState y:AwaitCommand ; s:contains y:AwaitCommand , y:Choose , y:Acknowledge ,
                y:Execute , y:Refuse , y:Behead , y:receiveCommand , y:fulfill , y:acknowledge , y:noMore , y:declare .
            y:AwaitCommand a s:ReceiveState , s:InitialStateOfBehavior ; rdfs:label "Wait for Command" .
            y:Choose a s:DoState ; rdfs:label "Decide how to proceed" .
            y:Acknowledge a s:SendState ; rdfs:label "Acknowledge" .
            y:Execute a s:DoState , s:EndState ; rdfs:label "Execute the command" .
            y:Refuse a s:SendState ; rdfs:label "Refuse the command" .
            y:Behead a s:DoState , s:EndState ; rdfs:label "Go on and behead the king" .
            y:receiveCommand a s:ReceiveTransition ; s:hasSourceState y:AwaitCommand ; s:hasTargetState y:Choose ; s:hasTransitionCondition y:c4 .
            y:c4 a s:ReceiveTransitionCondition ; s:requiresMessageSentFrom y:King ; s:requiresReceptionOfMessage y:Command .
            y:fulfill a s:DoTransition ; s:hasSourceState y:Choose ; s:hasTargetState y:Acknowledge .
            y:acknowledge a s:SendTransition ; s:hasSourceState y:Acknowledge ; s:hasTargetState y:Execute ; s:hasTransitionCondition y:c5 .
            y:c5 a s:SendTransitionCondition ; s:requiresMessageSentTo y:King ; s:requiresSendingOfMessage y:Acknowledgment .
            y:noMore a s:DoTransition ; s:hasSourceState y:Choose ; s:hasTargetState y:Refuse .
            y:declare a s:SendTransition ; s:hasSourceState y:Refuse ; s:hasTargetState y:Behead ; s:hasTransitionCondition y:c6 .
            y:c6 a s:SendTransitionCondition ; s:requiresMessageSentTo y:King ; s:requiresSendingOfMessage y:Republic .
            """;

    /** The customer as in 2016: the transitions that receive the answer lead nowhere. */
    private static final String WITHOUT_TARGET = CUSTOMER;

    /** The same with a placeholder: what follows is left open. */
    private static final String WITH_PLACEHOLDER = CUSTOMER.replace("s:hasSourceState x:Wait ;", "s:hasSourceState x:Wait ; s:hasTargetState x:Anything ;")
            + "x:CustomerBehavior s:contains x:Anything . x:Anything a a:StatePlaceHolder .\n";

    private static void check(String expected, String from, String to) {
        String king = KING.replace(from, to);
        assertEquals(from.equals(to), king.equals(KING), from);
        VerificationReport report = Models.verify(WITH_PLACEHOLDER, king);
        assertEquals(expected, broken(report), report.toString());
    }

    @Test
    void theCustomerIsKing() {
        check("valid", "", "");
    }

    @Test
    void transitionsWithoutTargetAreNotChecked() {
        VerificationReport report = Models.verify(WITHOUT_TARGET, KING);
        assertEquals("not fully checked", broken(report), report.toString());
    }

    @Test
    void theKingDecidesAndThenDoesNotCommand() {
        check("B5", "s:hasSourceState y:Decide ; s:hasTargetState y:GiveCommand", "s:hasSourceState y:Decide ; s:hasTargetState y:GoodTime");
    }

    @Test
    void theKingDoesNotWaitForAnAnswer() {
        check("B7", "s:hasSourceState y:GiveCommand ; s:hasTargetState y:Await", "s:hasSourceState y:GiveCommand ; s:hasTargetState y:GoodTime");
    }

    @Test
    void theKingDoesNotExpectARepublic() {
        check("B4", " ; a:implements x:receiveRejection", "");
    }

    @Test
    void theAnswerIsNoConfirmation() {
        check("N1", "\"Acknowledgment\" ; a:implements x:Confirmation", "\"Acknowledgment\"");
    }
}
