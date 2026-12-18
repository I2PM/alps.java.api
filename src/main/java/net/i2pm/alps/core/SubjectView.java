package net.i2pm.alps.core;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.core.vocab.Alps;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

final class SubjectView extends GraphElement implements Subject {

    SubjectView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public Kind kind() {
        return Kinds.read(Kinds.SUBJECT, this::is, Kind.OTHER);
    }

    @Override
    public boolean isFullySpecified() {
        return is(StandardPass.FullySpecifiedSubject);
    }

    @Override
    public boolean isStartSubject() {
        return is(StandardPass.StartSubject)
                || !subjectsWith(StandardPass.hasStartSubject, PassProcessModel.class).isEmpty();
    }

    @Override
    public void setStartSubject(boolean start) {
        if (start) {
            addType(StandardPass.StartSubject);
            enclosing(PassProcessModel.class).ifPresent(m -> ((GraphElement) m).link(StandardPass.hasStartSubject, this));
        } else {
            removeType(StandardPass.StartSubject);
            removeIncoming(StandardPass.hasStartSubject);
        }
    }

    @Override
    public boolean isMultiSubject() {
        return is(StandardPass.MultiSubject);
    }

    @Override
    public boolean isAbstract() {
        return is(Alps.AbstractSubject);
    }

    @Override
    public boolean isFinalized() {
        return is(Alps.FinalizedSubject);
    }

    @Override
    public OptionalInt maximumInstances() {
        return integer(StandardPass.hasMaximumSubjectInstanceRestriction);
    }

    @Override
    public void setMaximumInstances(int maximum) {
        setInteger(StandardPass.hasMaximumSubjectInstanceRestriction, maximum,
                "http://www.w3.org/2001/XMLSchema#nonNegativeInteger");
    }

    // ---------------------------------------------------------------- behaviors

    @Override
    public List<SubjectBehavior> behaviors() {
        return union(objects(StandardPass.containsBaseBehavior, SubjectBehavior.class),
                objects(StandardPass.containsBehavior, SubjectBehavior.class),
                subjectsWith(StandardPass.belongsTo, SubjectBehavior.class));
    }

    @Override
    public Optional<SubjectBehavior> baseBehavior() {
        return object(StandardPass.containsBaseBehavior, SubjectBehavior.class);
    }

    @Override
    public SubjectBehavior createBaseBehavior(String id) {
        return createBehavior(id, SubjectBehavior.Kind.BASE);
    }

    @Override
    public SubjectBehavior createBehavior(String id, SubjectBehavior.Kind kind) {
        if (kind == SubjectBehavior.Kind.BASE && baseBehavior().isPresent()) {
            throw new IllegalStateException(this + " already has a base behavior");
        }
        GraphElement behavior = document.createElement(id, Kinds.BEHAVIOR.get(kind));
        link(StandardPass.containsBehavior, behavior);
        if (kind == SubjectBehavior.Kind.BASE) link(StandardPass.containsBaseBehavior, behavior);
        // PASS tools also list behaviors in the layers and models that hold the subject.
        for (GraphElement container : containerElements()) {
            if (container instanceof ContainerView) container.link(StandardPass.contains, behavior);
        }
        ((SubjectBehavior) behavior).setPriority(1);   // as the PASS tools write it
        return (SubjectBehavior) behavior;
    }

    // ---------------------------------------------------------------- interaction

    @Override
    public List<MessageExchange> incomingMessageExchanges() {
        return union(objects(StandardPass.hasIncomingMessageExchange, MessageExchange.class),
                subjectsWith(StandardPass.hasReceiver, MessageExchange.class));
    }

    @Override
    public List<MessageExchange> outgoingMessageExchanges() {
        return union(objects(StandardPass.hasOutgoingMessageExchange, MessageExchange.class),
                subjectsWith(StandardPass.hasSender, MessageExchange.class));
    }

    // ---------------------------------------------------------------- relations to other subjects

    @Override
    public Optional<Subject> extendedSubject() {
        return object(Alps.extends_, Subject.class);
    }

    @Override
    public void setExtendedSubject(Subject extended) {
        setLink(Alps.extends_, extended);
    }

    @Override
    public List<Subject> implementedSubjects() {
        return objects(Alps.implements_, Subject.class);
    }

    @Override
    public Optional<Subject> referencedSubject() {
        return object(StandardPass.references, Subject.class);
    }

    @Override
    public void setReferencedSubject(Subject referenced) {
        setLink(StandardPass.references, referenced);
    }

    @Override
    public List<Subject> members() {
        return objects(StandardPass.contains, Subject.class);
    }

    @Override
    protected List<GraphElement> dependents() {
        List<GraphElement> result = new ArrayList<>();
        for (MessageExchange e : union(incomingMessageExchanges(), outgoingMessageExchanges())) result.add((GraphElement) e);
        return result;
    }
}
