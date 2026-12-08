package net.i2pm.alps.api;

import java.util.Optional;

/** A message exchange between two subjects ({@code MessageExchange}). */
public interface MessageExchange extends PassElement {

    Optional<Subject> sender();

    void setSender(Subject sender);

    Optional<Subject> receiver();

    void setReceiver(Subject receiver);

    /** The message sent ({@code hasMessageType}). */
    Optional<MessageSpecification> messageType();

    void setMessageType(MessageSpecification messageType);
}
