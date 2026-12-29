package net.i2pm.alps.api;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/** The behavior of a subject ({@code SubjectBehavior}): its states and transitions. */
public interface SubjectBehavior extends PassElement {

    /** What sort of behavior this is. */
    enum Kind {
        /** The subject's main behavior ({@code SubjectBaseBehavior}, or linked by {@code containsBaseBehavior}). */
        BASE,
        /** A behavior that guards states or behaviors ({@code GuardBehavior}). */
        GUARD,
        /** A reusable behavior that macro states call ({@code MacroBehavior}). */
        MACRO,
        /** An ALPS behavior extension ({@code ExtensionBehavior}). */
        EXTENSION,
        /** Any other behavior. */
        OTHER
    }

    Kind kind();

    /**
     * The subject this behavior belongs to. Tools also list the behavior of an extension in the subject it extends, for
     * tools that only know standard PASS: it belongs to the extension then.
     */
    Optional<Subject> subject();

    /** {@code hasPriorityNumber}. New behaviors get 1, as the PASS tools write it. */
    OptionalInt priority();

    /** Sets {@code hasPriorityNumber} (a positive number), replacing the previous one. */
    void setPriority(int priority);

    List<State> states();

    List<Transition> transitions();

    /** The initial state ({@code hasInitialState}, or the state typed {@code InitialStateOfBehavior}). */
    Optional<State> initialState();

    /** The end states ({@code hasEndState}, or the states typed {@code EndState}). */
    List<State> endStates();

    /** States a guard behavior guards ({@code guardsState}). */
    List<State> guardedStates();

    /** Behaviors a guard behavior guards ({@code guardsBehavior}). */
    List<SubjectBehavior> guardedBehaviors();

    // ---------------------------------------------------------------- editing

    /**
     * Adds a state. The first state added to a behavior without an initial state becomes the initial state.
     *
     * @throws IllegalArgumentException for {@link State.Kind#OTHER}
     */
    State createState(String id, State.Kind kind);

    /**
     * Adds a transition whose kind follows from the source state: send states get send transitions, receive
     * states receive transitions, all others do transitions.
     */
    Transition createTransition(String id, State source, State target);

    /** Adds a transition of the given kind. */
    Transition createTransition(String id, State source, State target, Transition.Kind kind);
}
