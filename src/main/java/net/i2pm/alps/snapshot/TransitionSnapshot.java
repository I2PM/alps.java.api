package net.i2pm.alps.snapshot;

import net.i2pm.alps.api.Transition;

import java.time.Duration;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * A transition of a {@link SubjectBehaviorSnapshot}, with what its condition says: for send and receive transitions the
 * message and partner, for time transitions the timeout.
 */
public final class TransitionSnapshot extends ElementSnapshot {

    private final Transition.Kind kind;
    private final Transition.AlpsType alpsType;
    private final Integer priority;
    private final String timeout;
    SubjectBehaviorSnapshot behavior;
    StateSnapshot source;
    StateSnapshot target;
    MessageSpecificationSnapshot message;
    SubjectSnapshot partner;
    MessageExchangeSnapshot messageExchange;

    TransitionSnapshot(Transition t) {
        super(t);
        this.kind = t.kind();
        this.alpsType = t.alpsType();
        OptionalInt p = t.priority();
        this.priority = p.isPresent() ? p.getAsInt() : null;
        this.timeout = t.timeout().orElse(null);
    }

    public Transition.Kind kind() {
        return kind;
    }

    public Transition.AlpsType alpsType() {
        return alpsType;
    }

    public boolean isSend() {
        return kind == Transition.Kind.SEND;
    }

    public boolean isReceive() {
        return kind == Transition.Kind.RECEIVE;
    }

    public Optional<SubjectBehaviorSnapshot> behavior() {
        return Optional.ofNullable(behavior);
    }

    public OptionalInt priority() {
        return priority == null ? OptionalInt.empty() : OptionalInt.of(priority);
    }

    public Optional<StateSnapshot> source() {
        return Optional.ofNullable(source);
    }

    public Optional<StateSnapshot> target() {
        return Optional.ofNullable(target);
    }

    /** For a send or receive transition: the message sent or received. */
    public Optional<MessageSpecificationSnapshot> messageType() {
        return Optional.ofNullable(message);
    }

    /** For a send transition the receiver, for a receive transition the sender. */
    public Optional<SubjectSnapshot> partner() {
        return Optional.ofNullable(partner);
    }

    /** The message exchange the condition refers to, if it states one. */
    public Optional<MessageExchangeSnapshot> messageExchange() {
        return Optional.ofNullable(messageExchange);
    }

    /** For a time transition: the timeout as written in the model (an ISO 8601 duration or a date). */
    public Optional<String> timeout() {
        return Optional.ofNullable(timeout);
    }

    /**
     * The timeout as a {@link Duration}, if it is a day-time duration Java can read ({@code PT5M}, {@code P1DT2H}).
     * Year-month durations ({@code P1M}) and invalid values such as {@code PT5M2,4S} give an empty result.
     */
    public Optional<Duration> timeoutDuration() {
        if (timeout == null) return Optional.empty();
        try {
            return Optional.of(Duration.parse(timeout));
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }
}
