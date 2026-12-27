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
 * and macro behaviors; the value stream (VSM) times and summary, element category times; and the model check
 * findings. Reports: {@link SimulationResult#report()}, {@link Reports#subjectsCsv} and {@link Reports#html}.
 */
public final class SiSi {

    /** SiSi's log: a summary of every run at INFO; subjects, findings and iterations at DEBUG. */
    static final org.slf4j.Logger LOG = org.slf4j.LoggerFactory.getLogger(SiSi.class);

    private SiSi() { }

    public static SimulationResult run(PassProcessModel model) {
        return run(model, SiSiSettings.defaults());
    }

    /** Runs on a model of a document; the document also gives the names of element categories. */
    public static SimulationResult run(PassProcessModel model, SiSiSettings settings) {
        return logged(model.iri(), settings, () -> new Simulation(model.snapshot(), settings, model.document()::labelOf).run());
    }

    /** Runs on a snapshot; element categories are then named by their IDs. */
    public static SimulationResult run(ProcessSnapshot model, SiSiSettings settings) {
        return logged(model.iri(), settings, () -> new Simulation(model, settings).run());
    }

    private static SimulationResult logged(String model, SiSiSettings settings,
                                           java.util.function.Supplier<SimulationResult> run) {
        long started = System.nanoTime();
        SimulationResult result;
        try {
            result = run.get();
        } catch (StackOverflowError e) {
            throw new IllegalStateException("The model cannot be simulated: too many of its subjects or behaviors depend on each other in a row");
        }
        if (LOG.isInfoEnabled()) {
            LOG.info("SiSi on {} (depth {}): {} subject(s), {} finding(s): {} construction, {} additional, {} runtime chance;"
                    + " {} ms", model, settings.maxRecursionDepth(), result.subjects().size(), result.findings().size(),
                    result.findings(Finding.Section.CONSTRUCTION).size(), result.findings(Finding.Section.ADDITIONAL).size(),
                    result.findings(Finding.Section.RUNTIME_CHANCE).size(), (System.nanoTime() - started) / 1_000_000);
        }
        return result;
    }
}
