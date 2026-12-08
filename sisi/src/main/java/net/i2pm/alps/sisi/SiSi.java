package net.i2pm.alps.sisi;

import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.snapshot.ProcessSnapshot;

/**
 * SiSi (SimpleSim) for Java: the model check and time/chance simulation of the ALPS Visio add-in, working on
 * alps-java-api models instead of Visio drawings.
 * <pre>{@code
 * SimulationResult result = SiSi.run(doc.processModels().get(0));
 * System.out.println(result.report());
 * }</pre>
 * <p>
 * Ported so far: the paths through each subject's behavior with the SimpleSim durations, choice chances, end
 * stay chances, timeouts, macros, billed times and costs; the communication between subjects (waiting times for
 * messages from the senders' response, first-send and trigger paths, transmission times, activation, interface
 * response definitions, the repeated calculation until all times are known); choice segments; extension, guard
 * and macro behaviors; and the model check findings. Not yet: the value stream summary and reports.
 */
public final class SiSi {

    private SiSi() { }

    public static SimulationResult run(PassProcessModel model) {
        return run(model.snapshot(), SiSiSettings.defaults());
    }

    public static SimulationResult run(PassProcessModel model, SiSiSettings settings) {
        return run(model.snapshot(), settings);
    }

    public static SimulationResult run(ProcessSnapshot model, SiSiSettings settings) {
        return new Simulation(model, settings).run();
    }
}
