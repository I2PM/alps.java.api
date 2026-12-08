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

    Simulation(ProcessSnapshot model, SiSiSettings settings) {
        this.model = model;
        this.settings = settings;
    }

    SimulationResult run() {
        for (MessageSnapshot m : model.messages()) readTransmissionTime(m);
        List<SubjectRun> order = new ArrayList<>();
        for (SubjectSnapshot s : model.subjects()) {
            String name = SubjectRun.nameOf(s);
            if (SubjectRun.isInterfaceKind(s.kind())) {
                SubjectRun run = new SubjectRun(name, s.iri(), s, null, true, this);
                run.initializeInterface();
                register(interfaceSubjects, run);
            } else {
                SubjectRun run = new SubjectRun(name, s.iri(), s, s.baseBehavior().orElse(null), false, this);
                run.initializeSubject();
                register(internalSubjects, run);
                order.add(run);
            }
        }
        reiterate();
        List<SubjectResult> results = new ArrayList<>();
        for (SubjectRun run : order) results.add(run.result());
        return new SimulationResult(results, List.copyOf(findings), settings);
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
    MacroRun macro(BehaviorSnapshot macro, SubjectRun caller, StateSnapshot callingState) {
        MacroRun done = macros.get(macro.iri());
        if (done != null) return done;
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
