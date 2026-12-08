package net.i2pm.alps.api;

import java.util.List;

/** The definition of a message ({@code MessageSpecification}). */
public interface MessageSpecification extends PassElement {

    /** Payload descriptions of the message ({@code containsPayloadDescription}). */
    List<PassElement> payloads();

    /** The message exchanges that send this message. */
    List<MessageExchange> exchanges();
}
