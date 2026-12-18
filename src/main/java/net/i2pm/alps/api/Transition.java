package net.i2pm.alps.api;

import java.time.Duration;
import java.util.Optional;
import java.util.OptionalInt;

/** A transition between two states ({@code Transition}). */
public interface Transition extends PassElement {

    /** What kind of transition this is. */
    enum Kind {
        /** Leaves a do state ({@code DoTransition}). */
        DO,
        /** Leaves a send state once the message is sent ({@code SendTransition}). */
        SEND,
        /** Leaves a receive state once the message arrived ({@code ReceiveTransition}). */
        RECEIVE,
        /** A timeout or reminder ({@code TimeTransition}; created as {@code DayTimeTimerTransition}). */
        TIME,
        /** Taken when sending failed ({@code SendingFailedTransition}). */
        SENDING_FAILED,
        /** Taken when the user cancels ({@code UserCancelTransition}). */
        USER_CANCEL,
        /** Any other transition. */
        OTHER
    }

    /** The ALPS transition type, if any. */
    enum AlpsType { NONE, ADVICE, FINALIZED, PRECEDENCE, TRIGGER, FLOW_RESTRICTOR }

    Kind kind();

    AlpsType alpsType();

    /** The behavior this transition belongs to. */
    Optional<SubjectBehavior> behavior();

    /** {@code hasPriorityNumber}. */
    OptionalInt priority();

    /** Sets {@code hasPriorityNumber} (a positive number), replacing the previous one. */
    void setPriority(int priority);

    Optional<State> source();

    void setSource(State source);

    Optional<State> target();

    void setTarget(State target);

    /** The transition condition ({@code hasTransitionCondition}). */
    Optional<TransitionCondition> condition();

    // ---------------------------------------------------------------- shortcuts to the condition

    /** The message a send or receive transition sends or waits for. */
    Optional<MessageSpecification> messageType();

    /** The subject a send transition sends to, or a receive transition expects a message from. */
    Optional<Subject> partner();

    /** The timeout of a time transition, as written in the model (an ISO 8601 duration such as {@code PT5M}). */
    Optional<String> timeout();

    /**
     * Sets what a send or receive transition sends or waits for, creating the condition if needed. The condition
     * is linked to the matching message exchange; if the model has none yet, one is created next to the
     * subject.
     *
     * @throws IllegalStateException if this is neither a send nor a receive transition
     */
    void setMessage(Subject partner, MessageSpecification message);

    /**
     * Sets the timeout of a time transition ({@code DayTimeTimerTransitionCondition}).
     *
     * @throws IllegalStateException if this is not a time transition
     */
    void setTimeout(Duration timeout);
}
