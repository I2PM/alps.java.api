package net.i2pm.alps.api;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/** A subject ({@code Subject}): an active participant in the process. */
public interface Subject extends PassElement {

    /** Whether this is a fully specified subject (with its own behavior) rather than, e.g., an interface subject. */
    boolean isFullySpecified();

    /** Whether this subject carries the {@code StartSubject} type or is a model's {@code hasStartSubject}. */
    boolean isStartSubject();

    /** All behaviors of this subject ({@code containsBehavior}, including the base behavior). */
    List<SubjectBehavior> behaviors();

    /** The base behavior ({@code containsBaseBehavior}). */
    Optional<SubjectBehavior> baseBehavior();

    List<MessageExchange> incomingMessageExchanges();

    List<MessageExchange> outgoingMessageExchanges();

    /** {@code hasMaximumSubjectInstanceRestriction}. */
    OptionalInt maximumInstances();
}
