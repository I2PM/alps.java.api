package net.i2pm.alps.snapshot;

import net.i2pm.alps.api.MessageSpecification;

import java.util.List;

/** A message specification of a {@link ProcessSnapshot}: a kind of message subjects exchange. */
public final class MessageSnapshot extends ElementSnapshot {

    private final List<String> payloadIris;

    MessageSnapshot(MessageSpecification source) {
        super(source);
        this.payloadIris = source.payloads().stream().map(p -> p.iri()).toList();
    }

    /** The IRIs of the message's payload descriptions. */
    public List<String> payloadIris() {
        return payloadIris;
    }
}
