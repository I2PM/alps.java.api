package net.i2pm.alps.core;

import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.vocab.Alps;
import net.i2pm.alps.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.List;
import java.util.OptionalInt;

final class ModelLayerView extends GraphElement implements ModelLayer {

    ModelLayerView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public List<PassElement> contents() {
        return objects(StandardPass.contains, PassElement.class);
    }

    @Override
    public List<Subject> subjects() {
        return objects(StandardPass.contains, Subject.class);
    }

    @Override
    public OptionalInt priority() {
        return integer(StandardPass.hasPriorityNumber);
    }

    @Override
    public List<ModelLayer> extendedLayers() {
        return objects(Alps.extends_, ModelLayer.class);
    }

    @Override
    public Subject createSubject(String id) {
        GraphElement subject = document.createElement(id, StandardPass.FullySpecifiedSubject);
        link(StandardPass.contains, subject);
        return (Subject) subject;
    }
}
