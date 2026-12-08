package net.i2pm.alps.snapshot;

import net.i2pm.alps.api.Subject;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/** A subject of a {@link ProcessSnapshot}. */
public final class SubjectSnapshot extends ElementSnapshot {

    private final Subject.Kind kind;
    private final boolean startSubject;
    private final boolean multiSubject;
    private final boolean isAbstract;
    private final Integer maximumInstances;
    List<SubjectBehaviorSnapshot> behaviors = List.of();
    SubjectBehaviorSnapshot baseBehavior;
    List<MessageExchangeSnapshot> incoming = List.of();
    List<MessageExchangeSnapshot> outgoing = List.of();
    SubjectSnapshot referencedSubject;
    SubjectSnapshot extendedSubject;

    SubjectSnapshot(Subject source) {
        super(source);
        this.kind = source.kind();
        this.startSubject = source.isStartSubject();
        this.multiSubject = source.isMultiSubject();
        this.isAbstract = source.isAbstract();
        OptionalInt max = source.maximumInstances();
        this.maximumInstances = max.isPresent() ? max.getAsInt() : null;
    }

    public Subject.Kind kind() {
        return kind;
    }

    public boolean isStartSubject() {
        return startSubject;
    }

    public boolean isMultiSubject() {
        return multiSubject;
    }

    public boolean isAbstract() {
        return isAbstract;
    }

    /** The maximum number of instances, if the model states one. */
    public OptionalInt maximumInstances() {
        return maximumInstances == null ? OptionalInt.empty() : OptionalInt.of(maximumInstances);
    }

    /** All behaviors of the subject: base, guard, macro and extension behaviors. */
    public List<SubjectBehaviorSnapshot> behaviors() {
        return behaviors;
    }

    /** The behavior the subject starts in. */
    public Optional<SubjectBehaviorSnapshot> baseBehavior() {
        return Optional.ofNullable(baseBehavior);
    }

    /** Message exchanges in which this subject is the receiver. */
    public List<MessageExchangeSnapshot> incomingMessageExchanges() {
        return incoming;
    }

    /** Message exchanges in which this subject is the sender. */
    public List<MessageExchangeSnapshot> outgoingMessageExchanges() {
        return outgoing;
    }

    /** For a subject extension (ALPS): the subject it extends, if it is in the same snapshot. */
    public Optional<SubjectSnapshot> extendedSubject() {
        return Optional.ofNullable(extendedSubject);
    }

    /** For an interface subject: the fully specified subject it stands for, if it is in the same snapshot. */
    public Optional<SubjectSnapshot> referencedSubject() {
        return Optional.ofNullable(referencedSubject);
    }
}
