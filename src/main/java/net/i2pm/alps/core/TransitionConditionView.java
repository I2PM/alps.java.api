package net.i2pm.alps.core;

import net.i2pm.alps.api.MessageExchange;
import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.api.TransitionCondition;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.Resource;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

final class TransitionConditionView extends GraphElement implements TransitionCondition {

    /** Properties holding the value of a time condition, most specific first. */
    private static final List<Property> TIME_VALUES = List.of(
            StandardPass.hasDayTimeDurationTimeOutTime, StandardPass.hasYearMonthDurationTimeOutTime,
            StandardPass.hasBusinessDayDurationTimeOutTime, StandardPass.hasDurationTimeOutTime,
            StandardPass.hasCalendarBasedFrequencyOrDate, StandardPass.hasTimeBasedReoccuranceFrequencyOrDate,
            StandardPass.hasReoccuranceFrequenyOrDate, StandardPass.hasTimeValue);

    TransitionConditionView(GraphDocument document, Resource resource) {
        super(document, resource);
    }

    @Override
    public Kind kind() {
        return Kinds.read(Kinds.CONDITION, this::is, Kind.OTHER);
    }

    @Override
    public Optional<Transition> transition() {
        return subjectsWith(StandardPass.hasTransitionCondition, Transition.class).stream().findFirst();
    }

    @Override
    public Optional<MessageSpecification> messageType() {
        return union(objects(StandardPass.requiresSendingOfMessage, MessageSpecification.class),
                objects(StandardPass.requiresReceptionOfMessage, MessageSpecification.class)).stream().findFirst();
    }

    @Override
    public Optional<Subject> partner() {
        return union(objects(StandardPass.requiresMessageSentTo, Subject.class),
                objects(StandardPass.requiresMessageSentFrom, Subject.class)).stream().findFirst();
    }

    @Override
    public Optional<MessageExchange> messageExchange() {
        return object(StandardPass.requiresPerformedMessageExchange, MessageExchange.class);
    }

    @Override
    public Optional<String> timeout() {
        for (Property p : TIME_VALUES) {
            Optional<String> value = string(p);
            if (value.isPresent()) return value;
        }
        return Optional.empty();
    }

    @Override
    public OptionalInt multiLowerBound() {
        OptionalInt send = integer(StandardPass.hasMultiSendLowerBound);
        return send.isPresent() ? send : integer(StandardPass.hasMultiReceiveLowerBound);
    }

    @Override
    public OptionalInt multiUpperBound() {
        OptionalInt send = integer(StandardPass.hasMultiSendUpperBound);
        return send.isPresent() ? send : integer(StandardPass.hasMultiReceiveUpperBound);
    }
}
