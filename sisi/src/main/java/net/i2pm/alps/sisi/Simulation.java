package net.i2pm.alps.sisi;

import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.snapshot.SubjectBehaviorSnapshot;
import net.i2pm.alps.snapshot.MessageSpecificationSnapshot;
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
import java.util.Optional;
import java.util.Set;

/**
 * One SiSi run over a process model (port of {@code SiSi_SimpleSim}): sets up the subjects, then recalculates
 * them until all times are known, then reports.
 */
final class Simulation {

    /** How many earlier messages to the same subject are tried when looking for the one a message answers. */
    static final int MAXIMUM_RESPONSE_CONTEXT_SKIPS = 5;

    /** How many steps one path may have; the calculation follows a path recursively. */
    static final int MAXIMUM_PATH_LENGTH = 500;

    /** Thrown while building a behavior's paths when they exceed the limits. */
    static final class TooManyPathsException extends RuntimeException {
        TooManyPathsException(String limit) {
            super(limit, null, false, false);
        }
    }

    /** The steps of all paths built so far. */
    private int pathSteps;
    /** While a macro is set up: the length of the path to the state calling it. */
    int callerPathLength;

    final ProcessSnapshot model;
    final SiSiSettings settings;
    boolean errorReportRun;
    /** The findings, each once (the first time it is found decides its section). */
    private final Map<List<String>, Finding> findings = new LinkedHashMap<>();
    /** The section findings go to: the phase of the run. */
    private Finding.Section section = Finding.Section.CONSTRUCTION;
    /** How often the subjects were worked through to determine the times (for the log). */
    private int iterations;
    private final Map<String, SubjectRun> internalSubjects = new LinkedHashMap<>();
    private final Map<String, SubjectRun> interfaceSubjects = new LinkedHashMap<>();
    private final List<SubjectRun> macroRuns = new ArrayList<>();
    private final Map<String, MacroRun> macros = new HashMap<>();
    private final Set<String> macrosInProgress = new HashSet<>();
    private final Map<String, Distribution> transmissionTimes = new HashMap<>();
    /** Subjects' runs by behavior IRI, so a macro behavior that belongs to a subject is not simulated twice. */
    private final Map<String, SubjectRun> runsByBehavior = new HashMap<>();

    /** Labels of resources the snapshot does not hold (element category classes); empty without a document. */
    private final java.util.function.Function<String, java.util.Optional<String>> labelOf;
    /** message category (lower case) -> [label, count, time] */
    private final Map<String, Object[]> messageCategories = new LinkedHashMap<>();

    Simulation(ProcessSnapshot model, SiSiSettings settings) {
        this(model, settings, iri -> java.util.Optional.empty());
    }

    Simulation(ProcessSnapshot model, SiSiSettings settings,
               java.util.function.Function<String, java.util.Optional<String>> labelOf) {
        this.model = model;
        this.settings = settings;
        this.labelOf = labelOf;
    }

    /**
     * SiSi's category key of an element, "element type|category name": the ALPS exporter types a categorized element
     * with a class of the model named {@code <ElementType>_Category_<ID>}, labelled with the category's name.
     */
    String categoryKeyOf(net.i2pm.alps.snapshot.ElementSnapshot e) {
        for (String type : e.typeIris()) {
            String local = type.substring(Math.max(type.lastIndexOf('#'), type.lastIndexOf('/')) + 1);
            int i = local.indexOf("_Category_");
            if (i > 0) {
                String name = labelOf.apply(type).orElse(local.substring(i + "_Category_".length()));
                return local.substring(0, i) + "|" + name.trim();
            }
        }
        return "";
    }

    static String categoryName(String key) {
        int i = key.indexOf('|');
        return i < 0 ? "" : key.substring(i + 1);
    }

    /** Category times grouped by category name: total, and do, send and receive states (as SiSi groups them). */
    static List<CategoryTime> groupCategoryTimes(Map<String, Distribution> byKey) {
        Map<String, Distribution[]> groups = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        byKey.forEach((key, time) -> addCategoryTime(groups, names, key, time));
        List<CategoryTime> result = new ArrayList<>();
        groups.forEach((k, g) -> result.add(new CategoryTime(names.get(k), g[0].toStats(), g[1].toStats(),
                g[2].toStats(), g[3].toStats())));
        return result;
    }

    private static void addCategoryTime(Map<String, Distribution[]> groups, Map<String, String> names, String key,
                                        Distribution time) {
        int i = key.indexOf('|');
        if (i < 0) return;
        String elementType = key.substring(0, i);
        String name = key.substring(i + 1).trim();
        String groupKey = name.toLowerCase(java.util.Locale.ROOT);
        Distribution[] g = groups.computeIfAbsent(groupKey, k -> new Distribution[] {Distribution.known(),
                Distribution.known(), Distribution.known(), Distribution.known()});
        names.putIfAbsent(groupKey, name);
        g[0].add(time);
        switch (elementType) {
            case "DoState" -> g[1].add(time);
            case "SendState" -> g[2].add(time);
            case "ReceiveState" -> g[3].add(time);
            default -> { }
        }
    }

    SimulationResult run() {
        for (MessageSpecificationSnapshot m : model.messageSpecifications()) readTransmissionTime(m);
        // create all runs first, so subjects can find the subjects extending them
        Map<SubjectSnapshot, SubjectRun> runs = new LinkedHashMap<>();
        for (SubjectSnapshot s : model.subjects()) {
            String name = SubjectRun.nameOf(s);
            SubjectBehaviorSnapshot behavior = s.baseBehavior().orElse(s.behaviors().isEmpty() ? null : s.behaviors().get(0));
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
        section = Finding.Section.ADDITIONAL;
        reportGuardBehaviors(order);
        reiterate();
        List<SubjectResult> results = new ArrayList<>();
        for (SubjectRun run : order) results.add(run.result());
        SimulationResult result = new SimulationResult(results, List.copyOf(findings.values()), valueStreamSummary(results),
                settings);
        if (SiSi.LOG.isDebugEnabled()) {
            for (SubjectResult s : results) {
                SiSi.LOG.debug("SiSi subject {}: path tree of {} nodes, {} deep; active duration {}; end-state chances add"
                        + " up to {}", s.name(), s.pathTreeSize(), s.pathTreeDepth(), s.activeDuration(),
                        s.sumOfEndStateChances());
            }
            for (Finding f : result.findings()) SiSi.LOG.debug("SiSi finding {} {}", f.section(), f);
        }
        SiSi.LOG.debug("SiSi worked through the subjects {} time(s) to determine the times", iterations);
        return result;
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
            if (s.subject.kind() == net.i2pm.alps.api.Subject.Kind.GUARD_EXTENSION) continue;
            for (SubjectBehaviorSnapshot b : s.subject.behaviors()) {
                // Guards of a guard extension are reported there, even if the extended subject lists them too.
                if (b.kind() != SubjectBehavior.Kind.GUARD || !b.subject().equals(Optional.of(s.subject))) continue;
                guardFound = true;
                s.finding(Finding.Severity.NOTE, null, "Note: " + SubjectRun.nameOf(b) + " is a guard behavior of "
                        + s.name + ". Its runtime is not part of the runtime of the subject.");
            }
        }
        if (guardFound) {
            report(Finding.Severity.WARNING, "", "", "Warning: the model contains guard behaviors"
                    + " (interrupts at an unknown point in time). SimpleSim does not consider them in the runtimes -"
                    + " with guards the calculated runtimes are debatable.");
        }
    }

    private void register(Map<String, SubjectRun> into, SubjectRun run) {
        if (into.containsKey(run.name)) {
            report(Finding.Severity.WARNING, run.name, run.iri, "The subject name \"" + run.name
                    + "\" seems to exist multiple times within your model.  This does cause problems for model check"
                    + " and simulation.");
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
            iterations = i + 1;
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
        section = Finding.Section.RUNTIME_CHANCE;
        for (SubjectRun s : internal) s.calculateActiveDuration();
        errorReportRun = false;
    }

    private void readTransmissionTime(MessageSpecificationSnapshot m) {
        Distribution d = SimpleSimData.transmissionDuration(m, settings.sigmasForMinMax());
        String name = SubjectRun.nameOf(m);
        Distribution existing = transmissionTimes.get(name);
        if (existing == null) {
            transmissionTimes.put(name, d);
            String categoryKey = categoryKeyOf(m);
            if (!categoryKey.isEmpty()) {
                String categoryName = categoryName(categoryKey);
                Object[] group = messageCategories.computeIfAbsent(categoryName.toLowerCase(java.util.Locale.ROOT),
                        k -> new Object[] {categoryName, 0, Distribution.known()});
                ((Distribution) group[2]).add(d);
                group[1] = (Integer) group[1] + 1;
            }
        } else if (existing.mean != d.mean || existing.standardDeviation != d.standardDeviation
                || existing.min != d.min || existing.max != d.max) {
            report(Finding.Severity.WARNING, "", m.iri(), "Warning: the message label > " + name
                    + " < exists several times with different transmission times. SimpleSim uses the time of the"
                    + " first one found for all of them. Rename the messages to distinguish them.");
        }
    }

    /** Port of {@code addAndComputeSimpleSimVSMSummaryShape}, over all messages and simulated subjects. */
    private ValueStreamSummary valueStreamSummary(List<SubjectResult> results) {
        double mean = 0, min = 0, max = 0, convIn = 0, convEx = 0, infoIn = 0, infoEx = 0;
        for (MessageSpecificationSnapshot m : model.messageSpecifications()) {
            Distribution d = SimpleSimData.transmissionDuration(m, settings.sigmasForMinMax());
            mean += d.mean;
            min += d.min;
            max += d.max;
            switch (m.value(SimpleSimData.VSM_MESSAGE_TYPE).orElse("").trim()) {
                case "Conveyance Time (internal)" -> convIn += d.mean;
                case "Conveyance Time (external)" -> convEx += d.mean;
                case "Information Flow (internal)" -> infoIn += d.mean;
                case "Information Flow (external)" -> infoEx += d.mean;
                default -> { }
            }
        }
        Distribution main = Distribution.known(), secondary = Distribution.known(), waiting = Distribution.known();
        Map<String, Distribution[]> process = new LinkedHashMap<>();
        Map<String, String> names = new LinkedHashMap<>();
        for (SubjectResult r : results) {
            if (!r.simulated()) continue;
            addSums(main, r.vsmMainProcessing());
            addSums(secondary, r.vsmSecondaryProcessing());
            addSums(waiting, r.vsmWaiting());
        }
        for (SubjectRun run : internalSubjects.values()) {
            if (run.root == null || !run.rootValid) continue;
            run.root.categoryDurations.forEach((key, time) -> addCategoryTime(process, names, key, time));
        }
        List<CategoryTime> processCategories = new ArrayList<>();
        process.forEach((k, g) -> processCategories.add(new CategoryTime(names.get(k), g[0].toStats(),
                g[1].toStats(), g[2].toStats(), g[3].toStats())));
        List<ValueStreamSummary.MessageCategoryTime> messageCategoryTimes = new ArrayList<>();
        for (Object[] g : messageCategories.values()) {
            messageCategoryTimes.add(new ValueStreamSummary.MessageCategoryTime((String) g[0], (Integer) g[1],
                    ((Distribution) g[2]).toStats()));
        }
        Distribution transmission = Distribution.known();
        transmission.mean = mean;
        transmission.min = min;
        transmission.max = max;
        return new ValueStreamSummary(transmission.toStats(), TimeStats.toDuration(convIn), TimeStats.toDuration(convEx),
                TimeStats.toDuration(infoIn), TimeStats.toDuration(infoEx), main.toStats(), secondary.toStats(),
                waiting.toStats(), messageCategoryTimes, processCategories);
    }

    /** Adds mean, min and max (SiSi adds up the subjects' values without a deviation). */
    private static void addSums(Distribution sum, TimeStats t) {
        sum.mean += days(t.mean());
        sum.min += days(t.min());
        sum.max += days(t.max());
    }

    private static double days(java.time.Duration d) {
        return d.toNanos() / (24d * 60 * 60 * 1_000_000_000);
    }

    /** Counts a step of a path, {@code length} steps from its start. */
    void countPathStep(int length) {
        if (length > MAXIMUM_PATH_LENGTH) {
            throw new TooManyPathsException("a path has more than " + MAXIMUM_PATH_LENGTH + " steps");
        }
        if (pathSteps >= settings.maxPathSteps()) {
            throw new TooManyPathsException("the paths of the model have more than " + settings.maxPathSteps()
                    + " steps in total");
        }
        pathSteps++;
    }

    Distribution transmissionTime(String messageName) {
        return transmissionTimes.get(messageName);
    }

    SubjectRun subject(String name) {
        SubjectRun s = internalSubjects.get(name);
        if (s == null) s = interfaceSubjects.get(name);
        return s;
    }

    /** Records a finding in the current section, unless the same finding was recorded before. */
    void report(Finding.Severity severity, String subject, String elementIri, String message) {
        findings.putIfAbsent(List.of(severity.name(), subject, elementIri, message),
                new Finding(section, severity, subject, elementIri, message));
    }

    /** The run of a macro behavior, set up once; {@code null} for a macro that (indirectly) calls itself. */
    SubjectRun macro(SubjectBehaviorSnapshot macro, SubjectRun caller, StateSnapshot callingState, int pathLength) {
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
        int outer = callerPathLength;
        callerPathLength = pathLength;
        run.initializeSubject();
        callerPathLength = outer;
        macrosInProgress.remove(macro.iri());
        macros.put(macro.iri(), run);
        macroRuns.add(run);
        return run;
    }
}
