package net.i2pm.alps.sisi;

import net.i2pm.alps.snapshot.SubjectBehaviorSnapshot;

/** The simulation of a macro behavior; macro states add its time to their own. */
final class MacroRun extends SubjectRun {

    MacroRun(SubjectBehaviorSnapshot macro, Simulation simulation) {
        super(nameOf(macro), macro.iri(), null, macro, false, simulation);
    }
}
