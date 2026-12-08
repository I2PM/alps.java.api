package net.i2pm.alps.snapshot;

import net.i2pm.alps.api.State;

import java.util.List;
import java.util.Optional;

/** A state of a {@link SubjectBehaviorSnapshot}. */
public final class StateSnapshot extends ElementSnapshot {

    private final State.Kind kind;
    private final boolean initial;
    private final boolean end;
    private final String functionSpecificationIri;
    SubjectBehaviorSnapshot behavior;
    List<TransitionSnapshot> outgoing = List.of();
    List<TransitionSnapshot> incoming = List.of();
    SubjectBehaviorSnapshot macroBehavior;
    List<StateSnapshot> innerStates = List.of();
    StateSnapshot initialInnerState;
    StateSnapshot containingState;

    StateSnapshot(State source) {
        super(source);
        this.kind = source.kind();
        this.initial = source.isInitialState();
        this.end = source.isEndState();
        this.functionSpecificationIri = source.functionSpecification().map(f -> f.iri()).orElse(null);
    }

    public State.Kind kind() {
        return kind;
    }

    public boolean isInitialState() {
        return initial;
    }

    public boolean isEndState() {
        return end;
    }

    public boolean isSend() {
        return kind == State.Kind.SEND;
    }

    public boolean isReceive() {
        return kind == State.Kind.RECEIVE;
    }

    public boolean isDo() {
        return kind == State.Kind.DO;
    }

    public Optional<SubjectBehaviorSnapshot> behavior() {
        return Optional.ofNullable(behavior);
    }

    /** Transitions leaving this state: the choices an instance in this state has. */
    public List<TransitionSnapshot> outgoingTransitions() {
        return outgoing;
    }

    public List<TransitionSnapshot> incomingTransitions() {
        return incoming;
    }

    /** The IRI of the state's function specification (what a do state does), if any. */
    public Optional<String> functionSpecificationIri() {
        return Optional.ofNullable(functionSpecificationIri);
    }

    /** States inside this one (the paths of a choice segment, the states of a path or group state). */
    public List<StateSnapshot> innerStates() {
        return innerStates;
    }

    /** For a choice segment path: the state its inner flow starts in. */
    public Optional<StateSnapshot> initialInnerState() {
        return Optional.ofNullable(initialInnerState);
    }

    /** The state this one is inside (a choice segment path, choice segment or group state), if any. */
    public Optional<StateSnapshot> containingState() {
        return Optional.ofNullable(containingState);
    }

    /** For a macro state: the macro behavior it runs, if it is in the same snapshot. */
    public Optional<SubjectBehaviorSnapshot> macroBehavior() {
        return Optional.ofNullable(macroBehavior);
    }
}
