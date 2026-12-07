package net.i2pm.alps.api;

import java.util.Optional;

/** A transition between two states ({@code Transition}). */
public interface Transition extends PassElement {

    /** What kind of transition this is. */
    enum Kind { DO, SEND, RECEIVE, OTHER }

    Kind kind();

    Optional<State> source();

    Optional<State> target();

    /** The transition condition ({@code hasTransitionCondition}). */
    Optional<PassElement> condition();
}
