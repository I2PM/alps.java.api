package net.i2pm.alps.core;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.api.TransitionCondition;
import net.i2pm.alps.core.vocab.Alps;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Maps ontology classes to the Java view used for elements of that class.
 * <p>
 * For an element, the registry picks the most specific registered class the element has (with inference),
 * so a {@code DoState} gets the {@code State} view, and a class registered for {@code DoState} would win over it.
 * Extensions register their own classes and views here; a type that is not registered falls back to the view
 * of its nearest registered superclass, or to a plain {@link PassElement}.
 */
final class TypeRegistry {

    /** Creates the view object for one element. */
    @FunctionalInterface
    public interface ViewFactory {
        GraphElement create(GraphDocument document, Resource resource);
    }

    /** One registration: elements of {@code type} get views made by {@code factory}, implementing {@code kind}. */
    public record Entry(Resource type, Class<? extends PassElement> kind, ViewFactory factory) { }

    private final List<Entry> entries = new ArrayList<>();

    /**
     * A registry with the views this library provides. The last registration wins for an element with two unrelated
     * types (a mistake in the model), so the containers come last: a process model that is also typed as a state stays a
     * process model and keeps its contents. All PASS libraries use this order (alps.conformance, FORMAT.md).
     */
    public static TypeRegistry standard() {
        TypeRegistry r = new TypeRegistry();
        r.register(StandardPass.MessageSpecification, MessageSpecification.class, MessageSpecificationView::new);
        r.register(StandardPass.MessageExchange, MessageExchange.class, MessageExchangeView::new);
        r.register(StandardPass.TransitionCondition, TransitionCondition.class, TransitionConditionView::new);
        r.register(StandardPass.Transition, Transition.class, TransitionView::new);
        r.register(StandardPass.State, State.class, StateView::new);
        r.register(StandardPass.SubjectBehavior, SubjectBehavior.class, SubjectBehaviorView::new);
        r.register(StandardPass.Subject, Subject.class, SubjectView::new);
        r.register(Alps.ModelLayer, ModelLayer.class, ModelLayerView::new);
        r.register(StandardPass.PASSProcessModel, PassProcessModel.class, ProcessModelView::new);
        return r;
    }

    /** Registers a view for an ontology class. Later registrations win when two classes are equally specific. */
    public void register(Resource type, Class<? extends PassElement> kind, ViewFactory factory) {
        entries.add(0, new Entry(type, kind, factory));
    }

    /** The registration to use for an element, if any registered class applies. */
    Optional<Entry> select(GraphDocument doc, Resource element) {
        List<Entry> matching = entries.stream().filter(e -> doc.hasType(element, e.type())).toList();
        return matching.stream()
                .filter(e -> matching.stream().noneMatch(other -> !other.type().equals(e.type())
                        && doc.isSubClassOf(other.type(), e.type())))
                .findFirst();
    }
}
