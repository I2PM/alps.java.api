package net.i2pm.alps.api;

import java.util.List;

/**
 * A state in a subject behavior ({@code State}).
 * <p>
 * Initial and end are roles, not kinds: a {@code DoState} may also be initial and end at the same time.
 */
public interface State extends PassElement {

    /** What the state does. */
    enum Kind { DO, SEND, RECEIVE, OTHER }

    Kind kind();

    boolean isInitialState();

    boolean isEndState();

    List<Transition> outgoingTransitions();

    List<Transition> incomingTransitions();
}
