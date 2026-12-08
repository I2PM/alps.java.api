package net.i2pm.alps.api;

import java.util.List;

/**
 * An element that holds the interaction level of a model (its subject interaction diagram): a
 * {@link PassProcessModel} or a {@link ModelLayer}.
 * <p>
 * Elements created in a layer are contained by the layer and by the process model the layer belongs to,
 * which is how PASS tools write layered models.
 */
public interface InteractionContainer extends PassElement {

    /** Elements this container contains directly ({@code contains}). */
    List<PassElement> contents();

    /** The subjects in this container (for a process model: across all layers). */
    List<Subject> subjects();

    /** The message specifications in this container (for a process model: across all layers). */
    List<MessageSpecification> messageSpecifications();

    /** The message exchanges in this container (for a process model: across all layers). */
    List<MessageExchange> messageExchanges();

    /** Adds a new fully specified subject. */
    Subject createSubject(String id);

    /** Adds a new subject of the given kind, e.g. an interface subject or a guard extension. */
    Subject createSubject(String id, Subject.Kind kind);

    /** Adds a new message specification (a message type). */
    MessageSpecification createMessageSpecification(String id);

    /** Adds a new message exchange: {@code sender} may send {@code message} to {@code receiver}. */
    MessageExchange createMessageExchange(String id, Subject sender, Subject receiver, MessageSpecification message);
}
