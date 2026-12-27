import net.i2pm.alps.api.*;

import java.io.IOException;
import java.nio.file.Path;

/**
 * The program of docs/WORKING_TOGETHER.md, complete. Run it with a folder for its files (default: the current folder).
 * The parts between the "// [name]" and "// [/name]" lines are shown in the tutorial; a test checks that they match.
 */
public class WorkingTogether {

    public static void main(String[] args) throws IOException {
        Path file = Path.of(args.length > 0 ? args[0] : ".").resolve("order-process.ttl");

        // [setup]
        PassDocument doc = PassDocument.create("http://example.org/order");
        ModelLayer layer = doc.createProcessModel("OrderProcess").createLayer("BaseLayer");
        Subject customer = layer.createSubject("Customer");
        customer.setLabel("Customer", "en");
        SubjectBehavior behavior = customer.createBaseBehavior("SBD_Customer");
        State sendOrder = behavior.createState("SendOrder", State.Kind.SEND);
        State done = behavior.createState("Done", State.Kind.DO);
        done.setEndState(true);
        behavior.createTransition("OrderSent", sendOrder, done)
                .setMessage(layer.createSubject("Shop"), layer.createMessageSpecification("Order"));
        doc.saveAs(ModelLocation.file(file));
        // [/setup]

        // [open]
        PassDocument anna = PassDocument.open(file);
        PassDocument ben = PassDocument.open(file);

        ben.elementById("Customer", Subject.class).orElseThrow().setLabel("Kunde", "de");
        ben.save();
        System.out.println("Ben: saved");
        // [/open]

        // [conflict]
        State pay = anna.elementById("SBD_Customer", SubjectBehavior.class).orElseThrow()
                .createState("Pay", State.Kind.DO);
        Transition orderSent = anna.elementById("OrderSent", Transition.class).orElseThrow();
        State end = orderSent.target().orElseThrow();
        orderSent.setTarget(pay);
        anna.elementById("SBD_Customer", SubjectBehavior.class).orElseThrow().createTransition("Paid", pay, end);
        try {
            anna.save();
        } catch (ConcurrentChangeException e) {
            System.out.println("Anna: not saved, someone else was faster");
        }
        // [/conflict]

        // [merge]
        PassMerge.Result merge = anna.mergeWithStored();
        System.out.println("Anna: merged, conflicts: " + merge.conflicts().size());
        anna = merge.merged();
        anna.save();

        PassDocument now = PassDocument.open(file);
        System.out.println("labels: " + now.elementById("Customer", Subject.class).orElseThrow().labels().values());
        System.out.println("states: " + now.elementById("SBD_Customer", SubjectBehavior.class).orElseThrow().states()
                .stream().map(s -> s.id().orElse("?")).toList());
        // [/merge]

        // [collision]
        ben = PassDocument.open(file);
        ben.elementById("Customer", Subject.class).orElseThrow().setLabel("Buyer", "en");
        ben.save();
        anna.elementById("Customer", Subject.class).orElseThrow().setLabel("Client", "en");

        merge = anna.mergeWithStored();
        for (PassMerge.Conflict conflict : merge.conflicts()) {
            System.out.println(conflict.kind() + ": " + conflict.text().substring(conflict.text().indexOf("base")));
        }
        anna = merge.merged();
        anna.elementById("Customer", Subject.class).orElseThrow().setLabel("Client", "en");    // Anna decides
        anna.save();
        System.out.println("now: " + PassDocument.open(file).elementById("Customer", Subject.class).orElseThrow()
                .label().orElse("?"));
        // [/collision]

        // [hash]
        anna.save(file.resolveSibling("order-process.owl"));
        PassDocument copy = PassDocument.load(file.resolveSibling("order-process.owl"));
        System.out.println("same content: " + copy.contentHash().equals(anna.contentHash()));
        // [/hash]
    }

    /** Shown in the tutorial, but not run: it needs a server. */
    static void onAServer(PassDocument doc, String user, String password) throws IOException {
        // [server]
        HttpLocation location = HttpLocation.graph("https://example.org/models/data", "http://example.org/order")
                .credentials(Credentials.basic(user, password));
        doc.saveAs(location);                                   // put the model there
        PassDocument shared = PassDocument.open(location);      // and from now on work as with a file
        shared.save();
        // [/server]
    }
}
