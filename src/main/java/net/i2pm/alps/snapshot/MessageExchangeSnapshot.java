package net.i2pm.alps.snapshot;

import net.i2pm.alps.api.MessageExchange;

import java.util.Optional;

/** A message exchange of a {@link ProcessSnapshot}: which subject may send which message to which other. */
public final class MessageExchangeSnapshot extends ElementSnapshot {

    SubjectSnapshot sender;
    SubjectSnapshot receiver;
    MessageSpecificationSnapshot message;

    MessageExchangeSnapshot(MessageExchange source) {
        super(source);
    }

    public Optional<SubjectSnapshot> sender() {
        return Optional.ofNullable(sender);
    }

    public Optional<SubjectSnapshot> receiver() {
        return Optional.ofNullable(receiver);
    }

    public Optional<MessageSpecificationSnapshot> messageType() {
        return Optional.ofNullable(message);
    }
}
