package net.i2pm.alps.core;

import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.List;
import java.util.Optional;

final class SubjectBehaviorView extends GraphElement implements SubjectBehavior {

    SubjectBehaviorView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public Optional<Subject> subject() {
        return union(objects(StandardPass.belongsTo, Subject.class),
                subjectsWith(StandardPass.containsBehavior, Subject.class),
                subjectsWith(StandardPass.containsBaseBehavior, Subject.class)).stream().findFirst();
    }

    @Override
    public List<State> states() {
        return union(objects(StandardPass.contains, State.class), subjectsWith(StandardPass.belongsTo, State.class));
    }

    @Override
    public List<Transition> transitions() {
        return union(objects(StandardPass.contains, Transition.class),
                subjectsWith(StandardPass.belongsTo, Transition.class));
    }

    @Override
    public Optional<State> initialState() {
        Optional<State> declared = object(StandardPass.hasInitialState, State.class);
        return declared.isPresent() ? declared : states().stream().filter(State::isInitialState).findFirst();
    }
}
