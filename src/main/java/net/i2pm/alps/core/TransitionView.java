package net.i2pm.alps.core;

import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.Optional;

final class TransitionView extends GraphElement implements Transition {

    TransitionView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public Kind kind() {
        if (is(StandardPass.DoTransition)) return Kind.DO;
        if (is(StandardPass.SendTransition)) return Kind.SEND;
        if (is(StandardPass.ReceiveTransition)) return Kind.RECEIVE;
        return Kind.OTHER;
    }

    @Override
    public Optional<State> source() {
        return union(objects(StandardPass.hasSourceState, State.class),
                subjectsWith(StandardPass.hasOutgoingTransition, State.class)).stream().findFirst();
    }

    @Override
    public Optional<State> target() {
        return union(objects(StandardPass.hasTargetState, State.class),
                subjectsWith(StandardPass.hasIncomingTransition, State.class)).stream().findFirst();
    }

    @Override
    public Optional<PassElement> condition() {
        return object(StandardPass.hasTransitionCondition, PassElement.class);
    }
}
