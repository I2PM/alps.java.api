package net.i2pm.alps.api;

import java.util.Optional;
import java.util.OptionalInt;

/** The condition under which a transition may be taken ({@code TransitionCondition}). */
public interface TransitionCondition extends PassElement {

    /** What kind of condition this is. */
    enum Kind { DO, SEND, RECEIVE, SENDING_FAILED, TIME, OTHER }

    Kind kind();

    /** The transition that has this condition. */
    Optional<Transition> transition();

    /** The message to send or receive ({@code requiresSendingOfMessage} / {@code requiresReceptionOfMessage}). */
    Optional<MessageSpecification> messageType();

    /** The receiver or the expected sender ({@code requiresMessageSentTo} / {@code requiresMessageSentFrom}). */
    Optional<Subject> partner();

    /** The message exchange this condition belongs to ({@code requiresPerformedMessageExchange}). */
    Optional<MessageExchange> messageExchange();

    /** The timeout or reminder value of a time condition, as written in the model. */
    Optional<String> timeout();

    /** Lower bound for multi send or multi receive ({@code hasMultiSendLowerBound} / {@code hasMultiReceiveLowerBound}). */
    OptionalInt multiLowerBound();

    /** Upper bound for multi send or multi receive. */
    OptionalInt multiUpperBound();
}
