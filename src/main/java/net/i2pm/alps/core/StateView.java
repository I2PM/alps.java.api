package net.i2pm.alps.core;

import net.i2pm.alps.api.State;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.List;

final class StateView extends GraphElement implements State {

    StateView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public Kind kind() {
        if (is(StandardPass.DoState)) return Kind.DO;
        if (is(StandardPass.SendState)) return Kind.SEND;
        if (is(StandardPass.ReceiveState)) return Kind.RECEIVE;
        return Kind.OTHER;
    }

    @Override
    public boolean isInitialState() {
        return is(StandardPass.InitialStateOfBehavior)
                || !subjectsWith(StandardPass.hasInitialState, SubjectBehavior.class).isEmpty();
    }

    @Override
    public boolean isEndState() {
        return is(StandardPass.EndState) || !subjectsWith(StandardPass.hasEndState, SubjectBehavior.class).isEmpty();
    }

    @Override
    public List<Transition> outgoingTransitions() {
        return union(objects(StandardPass.hasOutgoingTransition, Transition.class),
                subjectsWith(StandardPass.hasSourceState, Transition.class));
    }

    @Override
    public List<Transition> incomingTransitions() {
        return union(objects(StandardPass.hasIncomingTransition, Transition.class),
                subjectsWith(StandardPass.hasTargetState, Transition.class));
    }
}
