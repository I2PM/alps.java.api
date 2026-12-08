package net.i2pm.alps.core;

import net.i2pm.alps.api.InteractionContainer;
import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.List;

/** Shared implementation of process models and layers. */
abstract class ContainerView extends GraphElement implements InteractionContainer {

    ContainerView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public List<PassElement> contents() {
        return objects(StandardPass.contains, PassElement.class);
    }

    @Override
    public Subject createSubject(String id) {
        return createSubject(id, Subject.Kind.FULLY_SPECIFIED);
    }

    @Override
    public Subject createSubject(String id, Subject.Kind kind) {
        return (Subject) createPart(id, Kinds.subjectType(kind));
    }

    @Override
    public MessageSpecification createMessageSpecification(String id) {
        return (MessageSpecification) createPart(id, StandardPass.MessageSpecification);
    }

    @Override
    public MessageExchange createMessageExchange(String id, Subject sender, Subject receiver,
                                                 MessageSpecification message) {
        MessageExchange exchange = (MessageExchange) createPart(id, StandardPass.MessageExchange);
        exchange.setSender(sender);
        exchange.setReceiver(receiver);
        exchange.setMessageType(message);
        return exchange;
    }

    /**
     * Creates an element contained by this container and, as PASS tools write it, by the process models that
     * contain this container.
     */
    GraphElement createPart(String id, Resource type) {
        GraphElement part = document.createElement(id, type);
        link(StandardPass.contains, part);
        for (PassProcessModel model : subjectsWith(StandardPass.contains, PassProcessModel.class)) {
            ((GraphElement) model).link(StandardPass.contains, part);
        }
        return part;
    }
}
