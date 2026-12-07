package net.i2pm.alps.api;

import java.util.List;
import java.util.Optional;

/** The behavior of a subject ({@code SubjectBehavior}): its states and transitions. */
public interface SubjectBehavior extends PassElement {

    /** The subject this behavior belongs to. */
    Optional<Subject> subject();

    List<State> states();

    List<Transition> transitions();

    /** The initial state ({@code hasInitialState}, or the state typed {@code InitialStateOfBehavior}). */
    Optional<State> initialState();
}
