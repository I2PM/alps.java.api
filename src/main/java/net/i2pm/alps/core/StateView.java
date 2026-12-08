package net.i2pm.alps.core;

import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.core.vocab.Alps;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

final class StateView extends GraphElement implements State {

    StateView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public Kind kind() {
        return Kinds.read(Kinds.STATE, this::is, Kind.OTHER);
    }

    @Override
    public Optional<SubjectBehavior> behavior() {
        return enclosing(SubjectBehavior.class);
    }

    @Override
    public boolean isInitialState() {
        return is(StandardPass.InitialStateOfBehavior)
                || !subjectsWith(StandardPass.hasInitialState, SubjectBehavior.class).isEmpty();
    }

    @Override
    public void setInitialState(boolean initial) {
        if (initial) {
            SubjectBehavior behavior = behavior().orElseThrow(() ->
                    new IllegalStateException(this + " belongs to no behavior"));
            behavior.states().stream().filter(s -> !s.equals(this)).forEach(s -> {
                if (s.isInitialState()) s.setInitialState(false);
            });
            ((GraphElement) behavior).removeAll(StandardPass.hasInitialState);
            addType(StandardPass.InitialStateOfBehavior);
            ((GraphElement) behavior).link(StandardPass.hasInitialState, this);
            removeAll(StandardPass.isInitialStateOf);
            link(StandardPass.isInitialStateOf, (GraphElement) behavior);
        } else {
            removeType(StandardPass.InitialStateOfBehavior);
            removeIncoming(StandardPass.hasInitialState);
            removeAll(StandardPass.isInitialStateOf);
        }
    }

    @Override
    public boolean isEndState() {
        return is(StandardPass.EndState) || !subjectsWith(StandardPass.hasEndState, SubjectBehavior.class).isEmpty();
    }

    @Override
    public void setEndState(boolean end) {
        if (end) {
            SubjectBehavior behavior = behavior().orElseThrow(() ->
                    new IllegalStateException(this + " belongs to no behavior"));
            addType(StandardPass.EndState);
            ((GraphElement) behavior).link(StandardPass.hasEndState, this);
        } else {
            removeType(StandardPass.EndState);
            removeIncoming(StandardPass.hasEndState);
            removeAll(StandardPass.isEndStateOf);
        }
    }

    @Override
    public boolean isAbstract() {
        return is(Alps.AbstractState);
    }

    @Override
    public boolean isFinalized() {
        return is(Alps.FinalizedState);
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

    @Override
    public Optional<PassElement> functionSpecification() {
        return object(StandardPass.hasFunctionSpecification, PassElement.class);
    }

    @Override
    public Optional<SubjectBehavior> macroBehavior() {
        return object(StandardPass.referencesMacroBehavior, SubjectBehavior.class);
    }

    @Override
    public Optional<State> referencedState() {
        return object(StandardPass.references, State.class);
    }

    @Override
    public Optional<State> initialInnerState() {
        return objects(StandardPass.hasInitialState, State.class).stream().findFirst();
    }

    @Override
    public List<State> innerStates() {
        return union(objects(StandardPass.contains, State.class), subjectsWith(StandardPass.belongsTo, State.class));
    }

    @Override
    protected List<GraphElement> dependents() {
        List<GraphElement> result = new ArrayList<>();
        for (Transition t : union(outgoingTransitions(), incomingTransitions())) result.add((GraphElement) t);
        // An Action groups a state with its outgoing transitions; without the state it is meaningless.
        for (GraphElement container : containerElements()) {
            if (container.is(StandardPass.Action)) result.add(container);
        }
        return result;
    }
}
