package net.i2pm.alps.sisi;

import java.util.Objects;

/**
 * One finding of SiSi's model check, as the Visio add-in reports it while building the paths.
 *
 * @param severity   {@code ERROR} for what breaks the model, {@code WARNING} for what makes the simulation
 *                   unreliable, {@code NOTE} for information
 * @param subject    the subject whose behavior the finding is in (its name)
 * @param elementIri the element it is about, or empty
 * @param message    SiSi's message
 */
public record Finding(Severity severity, String subject, String elementIri, String message) {

    public enum Severity { NOTE, WARNING, ERROR }

    public Finding {
        Objects.requireNonNull(severity);
        Objects.requireNonNull(subject);
        Objects.requireNonNull(elementIri);
        Objects.requireNonNull(message);
    }

    @Override
    public String toString() {
        return severity + " [" + subject + "] " + message;
    }
}
