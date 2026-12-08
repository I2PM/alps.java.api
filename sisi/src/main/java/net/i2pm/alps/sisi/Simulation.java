package net.i2pm.alps.sisi;

import net.i2pm.alps.api.Subject;
import net.i2pm.alps.snapshot.BehaviorSnapshot;
import net.i2pm.alps.snapshot.ProcessSnapshot;
import net.i2pm.alps.snapshot.StateSnapshot;
import net.i2pm.alps.snapshot.SubjectSnapshot;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** One SiSi run over a process model: the subjects' runs, macro runs and the collected findings. */
final class Simulation {

    final ProcessSnapshot model;
    final SiSiSettings settings;
    private final Set<Finding> findings = new LinkedHashSet<>();
    private final Map<String, MacroRun> macros = new HashMap<>();
    private final Set<String> macrosInProgress = new java.util.HashSet<>();

    Simulation(ProcessSnapshot model, SiSiSettings settings) {
        this.model = model;
        this.settings = settings;
    }

    SimulationResult run() {
        List<SubjectResult> results = new ArrayList<>();
        for (SubjectSnapshot s : model.subjects()) {
            if (s.kind() == Subject.Kind.INTERFACE) continue;  // placeholders: they have no behavior of their own
            String name = s.label().orElse(s.name()).replaceAll("\\s+", " ");
            SubjectRun run = new SubjectRun(name, s.iri(), s.baseBehavior().orElse(null), this);
            run.run();
            results.add(run.result(s));
        }
        return new SimulationResult(results, List.copyOf(findings), settings);
    }

    void report(Finding f) {
        findings.add(f);
    }

    /** The run of a macro behavior, computed once; {@code null} for a macro that (indirectly) calls itself. */
    MacroRun macro(BehaviorSnapshot macro, SubjectRun caller, StateSnapshot callingState) {
        MacroRun done = macros.get(macro.iri());
        if (done != null) return done;
        if (!macrosInProgress.add(macro.iri())) {
            caller.finding(Finding.Severity.WARNING, callingState, PathTree.describe(callingState)
                    + " - the macro " + macro.name() + " calls itself; its time is not counted again");
            return null;
        }
        MacroRun run = new MacroRun(macro, this);
        run.run();
        macrosInProgress.remove(macro.iri());
        macros.put(macro.iri(), run);
        return run;
    }
}
