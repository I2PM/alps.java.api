package net.i2pm.alps.core;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

final class SubjectView extends GraphElement implements Subject {

    SubjectView(GraphDocument document, Resource resource) {
        super(document, resource);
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
    public List<MessageExchange> incomingMessageExchanges() {
        return union(objects(StandardPass.hasIncomingMessageExchange, MessageExchange.class),
                subjectsWith(StandardPass.hasReceiver, MessageExchange.class));
    }

    @Override
    public List<MessageExchange> outgoingMessageExchanges() {
        return union(objects(StandardPass.hasOutgoingMessageExchange, MessageExchange.class),
                subjectsWith(StandardPass.hasSender, MessageExchange.class));
    }

    @Override
    public OptionalInt maximumInstances() {
        return integer(StandardPass.hasMaximumSubjectInstanceRestriction);
    }
}
