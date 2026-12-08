package net.i2pm.alps.sisi;

import net.i2pm.alps.snapshot.BehaviorSnapshot;

/** The simulation of a macro behavior; macro states add its time to their own. */
final class MacroRun extends SubjectRun {

    MacroRun(BehaviorSnapshot macro, Simulation simulation) {
        super(nameOf(macro), macro.iri(), null, macro, false, simulation);
    }
}
