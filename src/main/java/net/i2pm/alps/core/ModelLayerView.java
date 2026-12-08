package net.i2pm.alps.core;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.core.vocab.Alps;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

final class ModelLayerView extends ContainerView implements ModelLayer {

    ModelLayerView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public Kind kind() {
        return Kinds.read(Kinds.LAYER, this::is, Kind.STANDARD);
    }

    @Override
    public Optional<PassProcessModel> processModel() {
        return enclosing(PassProcessModel.class);
    }

    @Override
    public List<Subject> subjects() {
        return objects(StandardPass.contains, Subject.class);
    }

    @Override
    public List<MessageSpecification> messageSpecifications() {
        return objects(StandardPass.contains, MessageSpecification.class);
    }

    @Override
    public List<MessageExchange> messageExchanges() {
        return objects(StandardPass.contains, MessageExchange.class);
    }

    @Override
    public OptionalInt priority() {
        return integer(StandardPass.hasPriorityNumber);
    }

    @Override
    public void setPriority(int priority) {
        setInteger(StandardPass.hasPriorityNumber, priority, "http://www.w3.org/2001/XMLSchema#positiveInteger");
    }

    @Override
    public List<ModelLayer> extendedLayers() {
        return objects(Alps.extends_, ModelLayer.class);
    }

    @Override
    public List<ModelLayer> guardedLayers() {
        return objects(Alps.guardsLayer, ModelLayer.class);
    }
}
