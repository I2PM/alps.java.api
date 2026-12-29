package net.i2pm.alps.core;

import net.i2pm.alps.api.InteractionContainer;
import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.api.TransitionCondition;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

final class TransitionView extends GraphElement implements Transition {

    TransitionView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public Kind kind() {
        return Kinds.read(Kinds.TRANSITION, this::is, Kind.OTHER);
    }

    @Override
    public AlpsType alpsType() {
        return Kinds.read(Kinds.ALPS_TRANSITION, this::is, AlpsType.NONE);
    }

    @Override
    public Optional<SubjectBehavior> behavior() {
        return enclosing(SubjectBehavior.class);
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
    public Optional<State> source() {
        return union(objects(StandardPass.hasSourceState, State.class),
                subjectsWith(StandardPass.hasOutgoingTransition, State.class)).stream().findFirst();
    }

    @Override
    public void setSource(State source) {
        // Remove both directions of the old link, then write the direction PASS tools write.
        removeAll(StandardPass.hasSourceState);
        removeIncoming(StandardPass.hasOutgoingTransition);
        if (source != null) link(StandardPass.hasSourceState, element(source));
    }

    @Override
    public Optional<State> target() {
        return union(objects(StandardPass.hasTargetState, State.class),
                subjectsWith(StandardPass.hasIncomingTransition, State.class)).stream().findFirst();
    }

    @Override
    public void setTarget(State target) {
        removeAll(StandardPass.hasTargetState);
        removeIncoming(StandardPass.hasIncomingTransition);
        if (target != null) link(StandardPass.hasTargetState, element(target));
    }

    @Override
    public Optional<TransitionCondition> condition() {
        return object(StandardPass.hasTransitionCondition, TransitionCondition.class);
    }

    // ---------------------------------------------------------------- shortcuts to the condition

    @Override
    public Optional<MessageSpecification> messageType() {
        return condition().flatMap(TransitionCondition::messageType);
    }

    @Override
    public Optional<Subject> partner() {
        return condition().flatMap(TransitionCondition::partner);
    }

    @Override
    public Optional<String> timeout() {
        return condition().flatMap(TransitionCondition::timeout);
    }

    @Override
    public void setMessage(Subject partner, MessageSpecification message) {
        Kind kind = kind();
        if (kind != Kind.SEND && kind != Kind.RECEIVE) {
            throw new IllegalStateException(this + " is a " + kind + " transition; only send and receive transitions carry messages");
        }
        // Check both before changing anything, so a rejected call leaves the model as it was.
        if (partner != null) element(partner);
        if (message != null) element(message);
        boolean send = kind == Kind.SEND;
        GraphElement condition = conditionOfType(send ? StandardPass.SendTransitionCondition
                : StandardPass.ReceiveTransitionCondition);
        condition.setLink(send ? StandardPass.requiresSendingOfMessage : StandardPass.requiresReceptionOfMessage, message);
        condition.setLink(send ? StandardPass.requiresMessageSentTo : StandardPass.requiresMessageSentFrom, partner);
        Optional<Subject> own = behavior().flatMap(SubjectBehavior::subject);
        MessageExchange exchange = null;
        if (own.isPresent() && partner != null && message != null) {
            // A message exchange of another subject listing the behavior (the extended one) serves as well.
            List<Subject> owners = new ArrayList<>(List.of(own.get()));
            owners.addAll(((SubjectBehaviorView) behavior().get()).owners());
            for (Subject s : owners) {
                if (exchange == null) exchange = findExchange(send ? s : partner, send ? partner : s, message);
            }
            if (exchange == null) {
                exchange = createExchange(send ? own.get() : partner, send ? partner : own.get(), message);
            }
        }
        condition.setLink(StandardPass.requiresPerformedMessageExchange, exchange);
    }

    @Override
    public void setTimeout(Duration timeout) {
        if (kind() != Kind.TIME) {
            throw new IllegalStateException(this + " is a " + kind() + " transition; only time transitions have timeouts");
        }
        GraphElement condition = conditionOfType(StandardPass.DayTimeTimerTransitionCondition);
        condition.setValue(StandardPass.hasDayTimeDurationTimeOutTime.getURI(), timeout.toString(),
                "http://www.w3.org/2001/XMLSchema#dayTimeDuration");
    }

    /** The condition, created with the given type (contained by the behavior) if there is none. */
    private GraphElement conditionOfType(Resource type) {
        Optional<TransitionCondition> existing = condition();
        if (existing.isPresent()) return (GraphElement) existing.get();
        String base = id().map(GraphDocument::localName).orElse(GraphDocument.localName(iri())) + "_condition";
        GraphElement condition = document.createElement(document.freshId(base), type);
        link(StandardPass.hasTransitionCondition, condition);
        behavior().ifPresent(b -> ((GraphElement) b).link(StandardPass.contains, condition));
        return condition;
    }

    private static MessageExchange findExchange(Subject sender, Subject receiver, MessageSpecification message) {
        for (MessageExchange e : sender.outgoingMessageExchanges()) {
            if (e.receiver().equals(Optional.of(receiver)) && e.messageType().equals(Optional.of(message))) return e;
        }
        return null;
    }

    private MessageExchange createExchange(Subject sender, Subject receiver, MessageSpecification message) {
        // Create it where the sending subject lives, preferring its layer over the whole model.
        List<GraphElement> containers = new ArrayList<>(((GraphElement) sender).containerElements());
        containers.sort((a, b) -> Boolean.compare(!(a instanceof ModelLayer), !(b instanceof ModelLayer)));
        InteractionContainer home = containers.stream().filter(InteractionContainer.class::isInstance)
                .map(InteractionContainer.class::cast).findFirst()
                .orElseThrow(() -> new IllegalStateException(sender + " is in no process model or layer"));
        String id = document.freshId(localId(message) + "_from_" + localId(sender) + "_to_" + localId(receiver));
        return home.createMessageExchange(id, sender, receiver, message);
    }

    private static String localId(Object element) {
        GraphElement e = (GraphElement) element;
        return GraphDocument.localName(e.id().orElse(e.iri()));
    }

    @Override
    protected List<GraphElement> dependents() {
        List<GraphElement> result = new ArrayList<>();
        for (TransitionCondition c : condition().stream().toList()) {
            // Only take the condition along if no other transition uses it.
            if (((GraphElement) c).subjectsWith(StandardPass.hasTransitionCondition, Transition.class).size() == 1) {
                result.add((GraphElement) c);
            }
        }
        return result;
    }
}
