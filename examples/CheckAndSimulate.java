import net.i2pm.alps.api.*;
import net.i2pm.alps.sisi.*;
import net.i2pm.alps.vocab.Alps;

import java.io.IOException;
import java.nio.file.Path;
import java.util.Locale;
import java.util.TreeMap;

/**
 * The program of docs/CHECK_AND_SIMULATE.md, complete. Run it with the path of holiday-request.owl. The parts between
 * the "// [name]" and "// [/name]" lines are shown in the tutorial; a test checks that they match.
 */
public class CheckAndSimulate {

    public static void main(String[] args) throws IOException {
        Path file = Path.of(args.length > 0 ? args[0] : "holiday-request.owl");

        // [load]
        PassDocument doc = PassDocument.load(file);
        for (LoadIssue issue : doc.loadIssues()) {
            System.out.println(issue.kind() + " in line " + issue.line());
        }
        // [/load]

        // [validate]
        for (ValidationIssue issue : doc.validate().issues()) {
            System.out.println(issue.severity() + " " + issue.rule() + ": " + issue.message());
        }
        // [/validate]

        // [repair]
        State decide = doc.elementById("Decide", State.class).orElseThrow();
        System.out.println("invalid duration: " + decide.value(Alps.hasSimpleSimDurationMeanValue).orElse("none"));
        decide.setValue(Alps.hasSimpleSimDurationMeanValue, "PT2H30M", "http://www.w3.org/2001/XMLSchema#dayTimeDuration");

        SubjectBehavior employee = doc.elementById("SBD_Employee", SubjectBehavior.class).orElseThrow();
        State rejected = employee.createState("StayAtWork", State.Kind.DO);
        rejected.setEndState(true);
        employee.createTransition("RejectionReceived", doc.elementById("AwaitAnswer", State.class).orElseThrow(), rejected)
                .setMessage(doc.elementById("Manager", Subject.class).orElseThrow(),
                        doc.elementById("Rejection", MessageSpecification.class).orElseThrow());
        System.out.println("findings now: " + doc.validate().issues().size());
        // [/repair]

        // [simulate]
        PassProcessModel model = doc.processModels().get(0);
        SimulationResult result = SiSi.run(model);
        for (SubjectResult subject : result.subjects()) {
            System.out.println(subject.name() + ": " + subject.activeDuration());
            System.out.println("  waiting: " + subject.waitingDuration());
            new TreeMap<>(subject.endStateChances()).forEach((state, chance) ->
                    System.out.println(String.format(Locale.ROOT, "  ends in %s: %.0f %%", state, chance * 100)));
        }
        // [/simulate]

        // [whatif]
        for (String duration : new String[] {"PT4H", "PT1H", "PT15M"}) {
            decide.setValue(Alps.hasSimpleSimDurationMeanValue, duration, "http://www.w3.org/2001/XMLSchema#dayTimeDuration");
            double hours = SiSi.run(model).subject("Employee").orElseThrow().activeDuration().meanHours();
            System.out.println(String.format(Locale.ROOT, "Manager decides in %s: %.2f hours", duration, hours));
        }
        // [/whatif]

        // [check]
        doc.elementById("ApprovalSent", Transition.class).orElseThrow().delete();
        ModelCheckReport check = ModelCheck.run(model);
        for (Finding finding : check.findings()) {
            System.out.println(finding.section() + " " + finding);
        }
        System.out.println(check.advice());
        // [/check]
    }
}
