package net.i2pm.alps.core;

import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

final class SubjectBehaviorView extends GraphElement implements SubjectBehavior {

    SubjectBehaviorView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public Kind kind() {
        Kind kind = Kinds.read(Kinds.BEHAVIOR, this::is, Kind.OTHER);
        if (kind == Kind.OTHER && !subjectsWith(StandardPass.containsBaseBehavior, Subject.class).isEmpty()) {
            return Kind.BASE;
        }
        return kind;
    }

    @Override
    public Optional<Subject> subject() {
        List<Subject> owners = owners();
        if (owners.size() < 2) return owners.stream().findFirst();
        List<Subject> extended = owners.stream()
                .flatMap(s -> s.extendedSubject().filter(e -> !e.equals(s)).stream()).toList();
        List<Subject> outermost = owners.stream().filter(s -> !extended.contains(s)).toList();
        if (outermost.isEmpty()) outermost = owners;   // subjects extending each other
        return outermost.stream().filter(SubjectBehaviorView::isExtension).findFirst()
                .or(outermost.stream()::findFirst);
    }

    /** All subjects that list this behavior: an extension and the subject it extends may both do. */
    List<Subject> owners() {
        return union(objects(StandardPass.belongsTo, Subject.class),
                subjectsWith(StandardPass.containsBehavior, Subject.class),
                subjectsWith(StandardPass.containsBaseBehavior, Subject.class));
    }

    private static boolean isExtension(Subject s) {
        return switch (s.kind()) {
            case EXTENSION, GUARD_EXTENSION, MACRO_EXTENSION -> true;
            default -> s.extendedSubject().isPresent();
        };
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

    @Override
    public List<State> endStates() {
        return union(objects(StandardPass.hasEndState, State.class),
                states().stream().filter(State::isEndState).toList());
    }

    @Override
    public List<State> guardedStates() {
        return objects(StandardPass.guardsState, State.class);
    }

    @Override
    public List<SubjectBehavior> guardedBehaviors() {
        return objects(StandardPass.guardsBehavior, SubjectBehavior.class);
    }

    // ---------------------------------------------------------------- editing

    @Override
    public State createState(String id, State.Kind kind) {
        if (kind == State.Kind.OTHER) {
            throw new IllegalArgumentException("Choose a specific state kind; OTHER has no ontology class to create");
        }
        boolean first = initialState().isEmpty();
        State state = (State) document.createElement(id, Kinds.STATE.get(kind));
        link(StandardPass.contains, (GraphElement) state);
        if (first) state.setInitialState(true);
        return state;
    }

    @Override
    public Transition createTransition(String id, State source, State target) {
        Transition.Kind kind = switch (source.kind()) {
            case SEND -> Transition.Kind.SEND;
            case RECEIVE -> Transition.Kind.RECEIVE;
            default -> Transition.Kind.DO;
        };
        return createTransition(id, source, target, kind);
    }

    @Override
    public Transition createTransition(String id, State source, State target, Transition.Kind kind) {
        element(source);
        element(target);
        Transition transition = (Transition) document.createElement(id, Kinds.transitionTypeToCreate(kind));
        link(StandardPass.contains, (GraphElement) transition);
        transition.setSource(source);
        transition.setTarget(target);
        return transition;
    }
}
