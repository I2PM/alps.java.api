package net.i2pm.alps.api;

import java.util.List;
import java.util.Optional;

/**
 * A state in a subject behavior ({@code State}).
 * <p>
 * Initial and end are roles, not kinds: a {@code DoState} may also be initial and end at the same time.
 */
public interface State extends PassElement {

    /** What the state does, from its most specific state class. */
    enum Kind {
        /** The subject does something ({@code DoState}). */
        DO,
        /** The subject sends a message ({@code SendState}). */
        SEND,
        /** The subject waits for a message ({@code ReceiveState}). */
        RECEIVE,
        /** The state runs a macro behavior ({@code MacroState}). */
        MACRO,
        /** A group of paths that may run in any order ({@code ChoiceSegment}). */
        CHOICE_SEGMENT,
        /** One path of a choice segment ({@code ChoiceSegmentPath}). */
        CHOICE_SEGMENT_PATH,
        /** A reference to a state elsewhere ({@code StateReference}). */
        REFERENCE,
        /** Returns from a macro to the calling behavior ({@code GenericReturnToOriginReference}). */
        RETURN_TO_ORIGIN,
        /** An ALPS group of states ({@code GroupState}). */
        GROUP,
        /** An ALPS placeholder for states yet to be modeled ({@code StatePlaceHolder}). */
        PLACEHOLDER,
        /** Any other state. */
        OTHER
    }

    Kind kind();

    /** The behavior this state belongs to. */
    Optional<SubjectBehavior> behavior();

    boolean isInitialState();

    /** Makes this state the initial state of its behavior (replacing the previous one), or removes that role. */
    void setInitialState(boolean initial);

    boolean isEndState();

    /** Adds or removes the end-state role. */
    void setEndState(boolean end);

    /** Whether this is an abstract ALPS state ({@code AbstractState}). */
    boolean isAbstract();

    /** Whether this is a finalized ALPS state ({@code FinalizedState}). */
    boolean isFinalized();

    List<Transition> outgoingTransitions();

    List<Transition> incomingTransitions();

    /** What the state does in detail ({@code hasFunctionSpecification}). */
    Optional<PassElement> functionSpecification();

    /** The behavior a macro state runs ({@code referencesMacroBehavior}). */
    Optional<SubjectBehavior> macroBehavior();

    /** The state a state reference stands for ({@code references}). */
    Optional<State> referencedState();

    /** States inside a choice segment, choice segment path or group state ({@code contains}). */
    List<State> innerStates();

    /** For a choice segment path: the state its inner flow starts in ({@code hasInitialState}). */
    Optional<State> initialInnerState();
}
