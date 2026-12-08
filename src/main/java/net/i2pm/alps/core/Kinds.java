package net.i2pm.alps.core;

import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.api.TransitionCondition;
import net.i2pm.alps.core.vocab.Alps;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Resource;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Predicate;

/**
 * Maps the kind enums of the API to ontology classes.
 * <p>
 * Each map is ordered: when reading, the first class an element has decides its kind, so more specific classes
 * come first. When creating, the class of the kind is the type the new element gets.
 */
final class Kinds {

    private Kinds() { }

    static final Map<Subject.Kind, Resource> SUBJECT = ordered(
            Subject.Kind.GUARD_EXTENSION, Alps.GuardExtension,
            Subject.Kind.MACRO_EXTENSION, Alps.MacroExtension,
            Subject.Kind.EXTENSION, Alps.SubjectExtension,
            Subject.Kind.INTERFACE, StandardPass.InterfaceSubject,
            Subject.Kind.GROUP, Alps.SubjectGroup,
            Subject.Kind.STAND_ALONE_MACRO, Alps.StandAloneMacroSubject,
            Subject.Kind.FULLY_SPECIFIED, StandardPass.FullySpecifiedSubject,
            Subject.Kind.OTHER, StandardPass.Subject);

    static final Map<SubjectBehavior.Kind, Resource> BEHAVIOR = ordered(
            SubjectBehavior.Kind.GUARD, StandardPass.GuardBehavior,
            SubjectBehavior.Kind.MACRO, StandardPass.MacroBehavior,
            SubjectBehavior.Kind.EXTENSION, Alps.ExtensionBehavior,
            SubjectBehavior.Kind.BASE, StandardPass.SubjectBaseBehavior,
            SubjectBehavior.Kind.OTHER, StandardPass.SubjectBehavior);

    static final Map<State.Kind, Resource> STATE = ordered(
            State.Kind.DO, StandardPass.DoState,
            State.Kind.SEND, StandardPass.SendState,
            State.Kind.RECEIVE, StandardPass.ReceiveState,
            State.Kind.MACRO, StandardPass.MacroState,
            State.Kind.CHOICE_SEGMENT_PATH, StandardPass.ChoiceSegmentPath,
            State.Kind.CHOICE_SEGMENT, StandardPass.ChoiceSegment,
            State.Kind.RETURN_TO_ORIGIN, StandardPass.GenericReturnToOriginReference,
            State.Kind.REFERENCE, StandardPass.StateReference,
            State.Kind.GROUP, Alps.GroupState,
            State.Kind.PLACEHOLDER, Alps.StatePlaceHolder,
            State.Kind.OTHER, StandardPass.State);

    /** Reading order; {@code TIME} is created as a day-time timer, see {@link #transitionTypeToCreate}. */
    static final Map<Transition.Kind, Resource> TRANSITION = ordered(
            Transition.Kind.SEND, StandardPass.SendTransition,
            Transition.Kind.RECEIVE, StandardPass.ReceiveTransition,
            Transition.Kind.DO, StandardPass.DoTransition,
            Transition.Kind.TIME, StandardPass.TimeTransition,
            Transition.Kind.SENDING_FAILED, StandardPass.SendingFailedTransition,
            Transition.Kind.USER_CANCEL, StandardPass.UserCancelTransition,
            Transition.Kind.OTHER, StandardPass.Transition);

    static final Map<Transition.AlpsType, Resource> ALPS_TRANSITION = ordered(
            Transition.AlpsType.ADVICE, Alps.AdviceTransitionType,
            Transition.AlpsType.FINALIZED, Alps.FinalizedTransitionType,
            Transition.AlpsType.PRECEDENCE, Alps.PrecedenceTransitionType,
            Transition.AlpsType.TRIGGER, Alps.TriggerTransitionType,
            Transition.AlpsType.FLOW_RESTRICTOR, Alps.FlowRestrictor);

    static final Map<TransitionCondition.Kind, Resource> CONDITION = ordered(
            TransitionCondition.Kind.SEND, StandardPass.SendTransitionCondition,
            TransitionCondition.Kind.RECEIVE, StandardPass.ReceiveTransitionCondition,
            TransitionCondition.Kind.DO, StandardPass.DoTransitionCondition,
            TransitionCondition.Kind.SENDING_FAILED, StandardPass.SendingFailedCondition,
            TransitionCondition.Kind.TIME, StandardPass.TimeTransitionCondition,
            TransitionCondition.Kind.OTHER, StandardPass.TransitionCondition);

    static final Map<ModelLayer.Kind, Resource> LAYER = ordered(
            ModelLayer.Kind.GUARD, Alps.GuardLayer,
            ModelLayer.Kind.MACRO, Alps.MacroLayer,
            ModelLayer.Kind.EXTENSION, Alps.ExtensionLayer,
            ModelLayer.Kind.ABSTRACT, Alps.AbstractLayer,
            ModelLayer.Kind.BASE, Alps.BaseLayer,
            ModelLayer.Kind.STANDARD, Alps.ModelLayer);

    static Resource subjectType(Subject.Kind kind) {
        return SUBJECT.get(kind);
    }

    static Resource transitionTypeToCreate(Transition.Kind kind) {
        return kind == Transition.Kind.TIME ? StandardPass.DayTimeTimerTransition : TRANSITION.get(kind);
    }

    /** The first kind whose class the element has, or {@code fallback}. */
    static <K> K read(Map<K, Resource> kinds, Predicate<Resource> has, K fallback) {
        for (var e : kinds.entrySet()) {
            if (has.test(e.getValue())) return e.getKey();
        }
        return fallback;
    }

    private static <K> Map<K, Resource> ordered(Object... pairs) {
        Map<K, Resource> map = new LinkedHashMap<>();
        for (int i = 0; i < pairs.length; i += 2) {
            @SuppressWarnings("unchecked") K key = (K) pairs[i];
            map.put(key, (Resource) pairs[i + 1]);
        }
        return map;
    }
}
