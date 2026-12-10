package net.i2pm.alps.sisi;

import java.util.Objects;

/**
 * One finding of SiSi's model check, as the Visio add-in reports it while building the paths.
 *
 * @param section    where the Visio add-in lists it: the phase of the run in which SiSi found it
 * @param severity   {@code ERROR} for what breaks the model, {@code WARNING} for what makes the simulation
 *                   unreliable, {@code NOTE} for information
 * @param subject    the subject whose behavior the finding is in (its name)
 * @param elementIri the element it is about, or empty
 * @param message    SiSi's message
 */
public record Finding(Section section, Severity severity, String subject, String elementIri, String message) {

    public enum Severity { NOTE, WARNING, ERROR }

    /**
     * The sections of the Visio add-in's model check report, in the order of a run. Construction problems come
     * first and should be fixed first: the findings of the later sections are often consequences of them.
     */
    public enum Section {
        /** Found while setting up the subjects and building their paths: the structure of the model is broken. */
        CONSTRUCTION,
        /** Found while working out the communication between the subjects (responses, triggers, guards). */
        ADDITIONAL,
        /** Found while calculating each subject's runtime: chances of paths and end states. */
        RUNTIME_CHANCE
    }

    public Finding {
        Objects.requireNonNull(section);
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
