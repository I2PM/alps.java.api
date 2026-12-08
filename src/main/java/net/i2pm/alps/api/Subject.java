package net.i2pm.alps.api;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/**
 * A subject ({@code Subject}): an active participant in the process.
 * <p>
 * {@link #kind()} tells what sort of subject it is. Being a start subject, a multi subject, abstract or
 * finalized are separate properties, since they combine with any kind.
 */
public interface Subject extends PassElement {

    /** What sort of subject this is, from its most specific subject class. */
    enum Kind {
        /** A subject with its own behavior ({@code FullySpecifiedSubject}). */
        FULLY_SPECIFIED,
        /** A placeholder for a subject described elsewhere ({@code InterfaceSubject}). */
        INTERFACE,
        /** An ALPS subject extension that adds behavior to another subject ({@code SubjectExtension}). */
        EXTENSION,
        /** A subject extension that guards another subject ({@code GuardExtension}). */
        GUARD_EXTENSION,
        /** A subject extension that provides macros ({@code MacroExtension}). */
        MACRO_EXTENSION,
        /** A group of subjects ({@code SubjectGroup}). */
        GROUP,
        /** A subject that only holds macros ({@code StandAloneMacroSubject}). */
        STAND_ALONE_MACRO,
        /** Any other subject. */
        OTHER
    }

    Kind kind();

    /** Whether the subject is typed {@code FullySpecifiedSubject} (an extension may be, too). */
    boolean isFullySpecified();

    /** Whether this subject carries the {@code StartSubject} type or is a model's {@code hasStartSubject}. */
    boolean isStartSubject();

    /** Marks or unmarks this subject as a start subject of its process model. */
    void setStartSubject(boolean start);

    /** Whether more than one instance may exist ({@code MultiSubject}). */
    boolean isMultiSubject();

    /** Whether this is an abstract ALPS subject ({@code AbstractSubject}). */
    boolean isAbstract();

    /** Whether this is a finalized ALPS subject ({@code FinalizedSubject}). */
    boolean isFinalized();

    /** {@code hasMaximumSubjectInstanceRestriction}. */
    OptionalInt maximumInstances();

    void setMaximumInstances(int maximum);

    // ---------------------------------------------------------------- behaviors

    /** All behaviors of this subject ({@code containsBehavior}, including the base behavior). */
    List<SubjectBehavior> behaviors();

    /** The base behavior ({@code containsBaseBehavior}). */
    Optional<SubjectBehavior> baseBehavior();

    /**
     * Adds the base behavior.
     *
     * @throws IllegalStateException if the subject already has one
     */
    SubjectBehavior createBaseBehavior(String id);

    /** Adds a behavior of the given kind ({@link SubjectBehavior.Kind#BASE} is the same as {@link #createBaseBehavior}). */
    SubjectBehavior createBehavior(String id, SubjectBehavior.Kind kind);

    // ---------------------------------------------------------------- interaction

    List<MessageExchange> incomingMessageExchanges();

    List<MessageExchange> outgoingMessageExchanges();

    // ---------------------------------------------------------------- relations to other subjects

    /** The subject this extension extends ({@code abstract-pass-ont:extends}). */
    Optional<Subject> extendedSubject();

    /** Sets the subject this extension extends; {@code null} removes it. */
    void setExtendedSubject(Subject extended);

    /** Subjects this one implements, e.g. an abstract subject of a specification ({@code abstract-pass-ont:implements}). */
    List<Subject> implementedSubjects();

    /** The subject an interface subject stands for ({@code references}). */
    Optional<Subject> referencedSubject();

    /** Sets the subject an interface subject stands for; {@code null} removes it. */
    void setReferencedSubject(Subject referenced);

    /** The members of a subject group ({@code contains}). */
    List<Subject> members();
}
