package net.i2pm.alps.core;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.Optional;

final class MessageExchangeView extends GraphElement implements MessageExchange {

    MessageExchangeView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public Optional<Subject> sender() {
        return object(StandardPass.hasSender, Subject.class);
    }

    @Override
    public Optional<Subject> receiver() {
        return object(StandardPass.hasReceiver, Subject.class);
    }

    @Override
    public Optional<MessageSpecification> messageType() {
        return object(StandardPass.hasMessageType, MessageSpecification.class);
    }
}
