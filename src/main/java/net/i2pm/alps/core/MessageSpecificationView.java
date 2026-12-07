package net.i2pm.alps.core;

import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.List;

final class MessageSpecificationView extends GraphElement implements MessageSpecification {

    MessageSpecificationView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public List<PassElement> payloads() {
        return objects(StandardPass.containsPayloadDescription, PassElement.class);
    }
}
