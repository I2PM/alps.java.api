package net.i2pm.alps.core;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.Optional;

final class MessageExchangeView extends GraphElement implements MessageExchange {

    MessageExchangeView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public Optional<Subject> sender() {
        return union(objects(StandardPass.hasSender, Subject.class),
                subjectsWith(StandardPass.hasOutgoingMessageExchange, Subject.class)).stream().findFirst();
    }

    @Override
    public void setSender(Subject sender) {
        removeAll(StandardPass.hasSender);
        removeIncoming(StandardPass.hasOutgoingMessageExchange);
        if (sender != null) link(StandardPass.hasSender, element(sender));
    }

    @Override
    public Optional<Subject> receiver() {
        return union(objects(StandardPass.hasReceiver, Subject.class),
                subjectsWith(StandardPass.hasIncomingMessageExchange, Subject.class)).stream().findFirst();
    }

    @Override
    public void setReceiver(Subject receiver) {
        removeAll(StandardPass.hasReceiver);
        removeIncoming(StandardPass.hasIncomingMessageExchange);
        if (receiver != null) link(StandardPass.hasReceiver, element(receiver));
    }

    @Override
    public Optional<MessageSpecification> messageType() {
        return object(StandardPass.hasMessageType, MessageSpecification.class);
    }

    @Override
    public void setMessageType(MessageSpecification messageType) {
        setLink(StandardPass.hasMessageType, messageType);
    }
}
