package net.i2pm.alps.sisi;

import net.i2pm.alps.snapshot.BehaviorSnapshot;
import net.i2pm.alps.snapshot.MessageSnapshot;
import net.i2pm.alps.snapshot.ProcessSnapshot;
import net.i2pm.alps.snapshot.StateSnapshot;
import net.i2pm.alps.snapshot.SubjectSnapshot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * One SiSi run over a process model (port of {@code SiSi_SimpleSim}): sets up the subjects, then recalculates
 * them until all times are known, then reports.
 */
final class Simulation {

    /** How many earlier messages to the same subject are tried when looking for the one a message answers. */
    static final int MAXIMUM_RESPONSE_CONTEXT_SKIPS = 5;

    final ProcessSnapshot model;
    final SiSiSettings settings;
    boolean errorReportRun;
    private final Set<Finding> findings = new LinkedHashSet<>();
    private final Map<String, SubjectRun> internalSubjects = new LinkedHashMap<>();
    private final Map<String, SubjectRun> interfaceSubjects = new LinkedHashMap<>();
    private final List<SubjectRun> macroRuns = new ArrayList<>();
    private final Map<String, MacroRun> macros = new HashMap<>();
    private final Set<String> macrosInProgress = new HashSet<>();
    private final Map<String, Distribution> transmissionTimes = new HashMap<>();
    /** Subjects' runs by behavior IRI, so a macro behavior that belongs to a subject is not simulated twice. */
    private final Map<String, SubjectRun> runsByBehavior = new HashMap<>();

    Simulation(ProcessSnapshot model, SiSiSettings settings) {
        this.model = model;
        this.settings = settings;
    }

    SimulationResult run() {
        for (MessageSnapshot m : model.messages()) readTransmissionTime(m);
        // create all runs first, so subjects can find the subjects extending them
        Map<SubjectSnapshot, SubjectRun> runs = new LinkedHashMap<>();
        for (SubjectSnapshot s : model.subjects()) {
            String name = SubjectRun.nameOf(s);
            BehaviorSnapshot behavior = s.baseBehavior().orElse(s.behaviors().isEmpty() ? null : s.behaviors().get(0));
            boolean isInterface = SubjectRun.isInterfaceKind(s.kind());
            runs.put(s, new SubjectRun(name, s.iri(), s, isInterface ? null : behavior, isInterface, this));
        }
        runs.forEach((s, run) -> s.extendedSubject().map(runs::get).ifPresent(base -> base.extendingSubjects.add(run)));

        List<SubjectRun> order = new ArrayList<>();
        for (SubjectRun run : runs.values()) {
            if (run.isInterface) {
                run.initializeInterface();
                register(interfaceSubjects, run);
            } else {
                MacroRun asMacro = run.behavior == null ? null : macros.get(run.behavior.iri());
                if (asMacro != null) {
                    // the behavior already ran as a called macro: use that run for the subject too
                    register(internalSubjects, asMacro);
                    order.add(asMacro);
                    continue;
                }
                run.initializeSubject();
                register(internalSubjects, run);
                order.add(run);
                if (run.behavior != null) runsByBehavior.put(run.behavior.iri(), run);
            }
        }
        reportGuardBehaviors(order);
        reiterate();
        List<SubjectResult> results = new ArrayList<>();
        for (SubjectRun run : order) results.add(run.result());
        return new SimulationResult(results, List.copyOf(findings), settings);
    }

    private void reportGuardBehaviors(List<SubjectRun> subjects) {
        boolean guardFound = false;
        for (SubjectRun s : subjects) {
            if (s.subject == null) continue;
            if (s.subject.kind() == net.i2pm.alps.api.Subject.Kind.GUARD_EXTENSION) {
                guardFound = true;
                s.finding(Finding.Severity.NOTE, null, "Note: " + s.name + " is a guard behavior. Its runtime (once"
                        + " it is triggered) is listed separately, but it is not part of the runtime of the guarded subject.");
            } else if (s.subject.kind() == net.i2pm.alps.api.Subject.Kind.EXTENSION) {
                s.finding(Finding.Severity.NOTE, null, "Note: " + s.name + " is an extension behavior. It is checked"
                        + " from all its entry points (state extensions with outgoing transitions), but its runtime is"
                        + " not meaningful. For a simulation, change the base behavior instead.");
            }
        }
        if (guardFound) {
            report(new Finding(Finding.Severity.WARNING, "", "", "Warning: the model contains guard behaviors"
                    + " (interrupts at an unknown point in time). SimpleSim does not consider them in the runtimes -"
                    + " with guards the calculated runtimes are debatable."));
        }
    }

    private void register(Map<String, SubjectRun> into, SubjectRun run) {
        if (into.containsKey(run.name)) {
            report(new Finding(Finding.Severity.WARNING, run.name, run.iri, "The subject name \"" + run.name
                    + "\" seems to exist multiple times within your model.  This does cause problems for model check"
                    + " and simulation."));
            return;
        }
        into.put(run.name, run);
    }

    /** Port of {@code reIterateSubjectsToDeterminRuntime}. */
    private void reiterate() {
        List<SubjectRun> internal = new ArrayList<>(internalSubjects.values());
        internal.addAll(macroRuns);
        int numberOfSubjects = internalSubjects.size() + interfaceSubjects.size();
        boolean allKnown = false;
        for (int i = 0; i <= numberOfSubjects + 3; i++) {
            allKnown = true;
            for (SubjectRun s : internal) {
                if (!s.allResponsePathsKnown()) {
                    allKnown = false;
                    s.tryToCalculateAllResponsePaths();
                }
                if (!s.allFirstSendPathsKnown()) {
                    allKnown = false;
                    s.tryToCalculateAllFirstSendPaths();
                }
                if (i == 1 && s.root != null) s.root.setPathsWithTriggerUsedToUnknown();
                if (!s.allTriggerPathsKnown()) {
                    s.runtimeClear = false;
                    allKnown = false;
                    s.tryToCalculateAllTriggerPaths(null);
                }
                if (!s.activeDurationKnown() || !s.waitingUntilActivation.known) {
                    allKnown = false;
                    s.tryToCalculateAllPaths();
                }
            }
            if (allKnown) break;
        }
        errorReportRun = true;
        for (SubjectRun s : internal) {
            s.checkAllStatesAndTransitionsInAPath();
            if (!allKnown) {
                if (!s.allResponsePathsKnown()) {
                    s.tryToCalculateAllResponsePaths();
                    if (!s.allFirstSendPathsKnown()) allKnown = false;
                }
                if (!s.allFirstSendPathsKnown()) {
                    allKnown = false;
                    s.tryToCalculateAllFirstSendPaths();
                }
                if (!s.allTriggerPathsKnown()) {
                    allKnown = false;
                    s.tryToCalculateAllTriggerPaths(null);
                }
                if (!s.activeDurationKnown() || !s.waitingUntilActivation.known) {
                    allKnown = false;
                    s.tryToCalculateAllPaths();
                }
                if (allKnown) break;
            }
        }
        for (SubjectRun s : internal) s.calculateActiveDuration();
        errorReportRun = false;
    }

    private void readTransmissionTime(MessageSnapshot m) {
        Distribution d = SimpleSimData.transmissionDuration(m, settings.sigmasForMinMax());
        String name = SubjectRun.nameOf(m);
        Distribution existing = transmissionTimes.get(name);
        if (existing == null) {
            transmissionTimes.put(name, d);
        } else if (existing.mean != d.mean || existing.standardDeviation != d.standardDeviation
                || existing.min != d.min || existing.max != d.max) {
            report(new Finding(Finding.Severity.WARNING, "", m.iri(), "Warning: the message label > " + name
                    + " < exists several times with different transmission times. SimpleSim uses the time of the"
                    + " first one found for all of them. Rename the messages to distinguish them."));
        }
    }

    Distribution transmissionTime(String messageName) {
        return transmissionTimes.get(messageName);
    }

    SubjectRun subject(String name) {
        SubjectRun s = internalSubjects.get(name);
        if (s == null) s = interfaceSubjects.get(name);
        return s;
    }

    void report(Finding f) {
        findings.add(f);
    }

    /** The run of a macro behavior, set up once; {@code null} for a macro that (indirectly) calls itself. */
    SubjectRun macro(BehaviorSnapshot macro, SubjectRun caller, StateSnapshot callingState) {
        MacroRun done = macros.get(macro.iri());
        if (done != null) return done;
        SubjectRun ofSubject = runsByBehavior.get(macro.iri());
        if (ofSubject != null && ofSubject.root != null) return ofSubject;
        if (!macrosInProgress.add(macro.iri())) {
            caller.finding(Finding.Severity.WARNING, callingState, PathTree.describe(callingState)
                    + " - the macro " + macro.name() + " calls itself; its time is not counted again");
            return null;
        }
        MacroRun run = new MacroRun(macro, this);
        run.initializeSubject();
        macrosInProgress.remove(macro.iri());
        macros.put(macro.iri(), run);
        macroRuns.add(run);
        return run;
    }
}
