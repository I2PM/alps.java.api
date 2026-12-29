package net.i2pm.alps.snapshot;

import net.i2pm.alps.api.SubjectBehavior;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/** A subject behavior of a {@link ProcessSnapshot}: its states and transitions. */
public final class SubjectBehaviorSnapshot extends ElementSnapshot {

    private final SubjectBehavior.Kind kind;
    private final Integer priority;
    SubjectSnapshot subject;
    /** All subjects that list the behavior: an extension and the subject it extends may both do. */
    final List<SubjectSnapshot> owners = new ArrayList<>();
    List<StateSnapshot> states = List.of();
    List<TransitionSnapshot> transitions = List.of();
    StateSnapshot initialState;
    List<StateSnapshot> endStates = List.of();

    SubjectBehaviorSnapshot(SubjectBehavior source) {
        super(source);
        this.kind = source.kind();
        OptionalInt p = source.priority();
        this.priority = p.isPresent() ? p.getAsInt() : null;
    }

    public SubjectBehavior.Kind kind() {
        return kind;
    }

    /** The subject the behavior belongs to (the extension, if the subject it extends lists the behavior too). */
    public Optional<SubjectSnapshot> subject() {
        return Optional.ofNullable(subject);
    }

    public OptionalInt priority() {
        return priority == null ? OptionalInt.empty() : OptionalInt.of(priority);
    }

    public List<StateSnapshot> states() {
        return states;
    }

    public List<TransitionSnapshot> transitions() {
        return transitions;
    }

    /** Where an instance of the behavior starts. */
    public Optional<StateSnapshot> initialState() {
        return Optional.ofNullable(initialState);
    }

    public List<StateSnapshot> endStates() {
        return endStates;
    }

    /** The state with the given ID. */
    public Optional<StateSnapshot> state(String id) {
        return states.stream().filter(s -> s.id().map(id::equals).orElse(false)).findFirst();
    }
}
