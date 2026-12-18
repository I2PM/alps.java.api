package net.i2pm.alps.core;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class ProcessModelView extends ContainerView implements PassProcessModel {

    ProcessModelView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public <T extends PassElement> List<T> elements(Class<T> kind) {
        // Walk everything reachable by containment, in both directions (some tools only write belongsTo).
        List<T> result = new ArrayList<>();
        Set<GraphElement> seen = new HashSet<>();
        Deque<GraphElement> todo = new ArrayDeque<>();
        todo.add(this);
        seen.add(this);
        while (!todo.isEmpty()) {
            for (GraphElement e : todo.poll().partElements()) {
                if (seen.add(e)) {
                    todo.add(e);
                    if (kind.isInstance(e)) result.add(kind.cast(e));
                }
            }
        }
        result.sort(java.util.Comparator.comparing(PassElement::iri));
        return List.copyOf(result);
    }

    @Override
    public List<ModelLayer> layers() {
        return objects(StandardPass.contains, ModelLayer.class);
    }

    @Override
    public List<Subject> subjects() {
        return elements(Subject.class);
    }

    @Override
    public List<MessageSpecification> messageSpecifications() {
        return elements(MessageSpecification.class);
    }

    @Override
    public List<MessageExchange> messageExchanges() {
        return elements(MessageExchange.class);
    }

    @Override
    public List<Subject> startSubjects() {
        return union(objects(StandardPass.hasStartSubject, Subject.class),
                subjects().stream().filter(Subject::isStartSubject).toList());
    }

    @Override
    public ModelLayer createLayer(String id) {
        return createLayer(id, ModelLayer.Kind.STANDARD);
    }

    @Override
    public ModelLayer createLayer(String id, ModelLayer.Kind kind) {
        // The PASS tools number the layers of a model 1, 2, ... in the order they are created.
        int priority = layers().stream().mapToInt(l -> l.priority().orElse(0)).max().orElse(0) + 1;
        GraphElement layer = document.createElement(id, Kinds.LAYER.get(kind));
        link(StandardPass.contains, layer);
        ((ModelLayer) layer).setPriority(priority);
        return (ModelLayer) layer;
    }

    @Override
    protected List<GraphElement> dependents() {
        // Everything inside the model goes with it, even elements another container shares.
        return elements(GraphElement.class);
    }
}
