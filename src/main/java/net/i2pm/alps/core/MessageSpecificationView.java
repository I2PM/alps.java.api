package net.i2pm.alps.core;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.ArrayList;
import java.util.List;

final class MessageSpecificationView extends GraphElement implements MessageSpecification {

    MessageSpecificationView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public List<PassElement> payloads() {
        return objects(StandardPass.containsPayloadDescription, PassElement.class);
    }

    @Override
    public List<MessageExchange> exchanges() {
        return subjectsWith(StandardPass.hasMessageType, MessageExchange.class);
    }

    @Override
    protected List<GraphElement> dependents() {
        List<GraphElement> result = new ArrayList<>();
        exchanges().forEach(e -> result.add((GraphElement) e));
        payloads().forEach(p -> result.add((GraphElement) p));
        return result;
    }
}
