package net.i2pm.alps.core;

import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.vocab.Alps;
import net.i2pm.alps.vocab.StandardPass;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.Resource;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

final class ProcessModelView extends GraphElement implements PassProcessModel {

    /** Properties that lead from a container to the elements inside it. */
    private static final List<Property> CONTAINMENT = List.of(
            StandardPass.contains, StandardPass.containsBehavior, StandardPass.containsBaseBehavior);

    ProcessModelView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public List<PassElement> contents() {
        return objects(StandardPass.contains, PassElement.class);
    }

    @Override
    public <T extends PassElement> List<T> allElements(Class<T> kind) {
        // Walk everything reachable by containment, in both directions (some tools only write belongsTo).
        List<T> result = new ArrayList<>();
        Set<GraphElement> seen = new HashSet<>();
        Deque<GraphElement> todo = new ArrayDeque<>();
        todo.add(this);
        seen.add(this);
        while (!todo.isEmpty()) {
            GraphElement current = todo.poll();
            List<GraphElement> next = new ArrayList<>();
            for (Property p : CONTAINMENT) next.addAll(current.objects(p, GraphElement.class));
            next.addAll(current.subjectsWith(StandardPass.belongsTo, GraphElement.class));
            for (GraphElement e : next) {
                if (seen.add(e)) {
                    todo.add(e);
                    if (kind.isInstance(e)) result.add(kind.cast(e));
                }
            }
        }
        return result;
    }

    @Override
    public List<ModelLayer> layers() {
        return objects(StandardPass.contains, ModelLayer.class);
    }

    @Override
    public List<Subject> subjects() {
        return allElements(Subject.class);
    }

    @Override
    public List<Subject> startSubjects() {
        return union(objects(StandardPass.hasStartSubject, Subject.class),
                subjects().stream().filter(s -> ((GraphElement) s).is(StandardPass.StartSubject)).toList());
    }

    @Override
    public ModelLayer createLayer(String id) {
        GraphElement layer = document.createElement(id, Alps.ModelLayer);
        link(StandardPass.contains, layer);
        return (ModelLayer) layer;
    }

    @Override
    public Subject createSubject(String id) {
        GraphElement subject = document.createElement(id, StandardPass.FullySpecifiedSubject);
        link(StandardPass.contains, subject);
        return (Subject) subject;
    }
}
