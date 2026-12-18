package net.i2pm.alps.examples;

import net.i2pm.alps.api.*;
import net.i2pm.alps.snapshot.*;

import java.io.IOException;
import java.nio.file.Path;

/**
 * The program of docs/GETTING_STARTED.md, complete. Run it with a folder for its files (default: the current folder).
 * The parts between the "// [name]" and "// [/name]" lines are shown in the tutorial; a test checks that they match.
 */
public class GettingStarted {

    public static void main(String[] args) throws IOException {
        Path folder = Path.of(args.length > 0 ? args[0] : ".");

        // [create]
        PassDocument doc = PassDocument.create("http://example.org/order");
        PassProcessModel model = doc.createProcessModel("OrderProcess");
        ModelLayer layer = model.createLayer("BaseLayer");
        layer.setPriority(1);

        Subject customer = layer.createSubject("Customer");
        customer.setLabel("Customer", "en");
        customer.setLabel("Kunde", "de");
        customer.setStartSubject(true);
        Subject shop = layer.createSubject("Shop");
        shop.setLabel("Shop", "en");

        MessageSpecification order = layer.createMessageSpecification("Order");
        order.setLabel("Order", "en");
        MessageSpecification delivery = layer.createMessageSpecification("Delivery");
        delivery.setLabel("Delivery", "en");
        // [/create]

        // [behaviors]
        SubjectBehavior customerBehavior = customer.createBaseBehavior("SBD_Customer");
        State sendOrder = customerBehavior.createState("SendOrder", State.Kind.SEND);    // the first state is the initial state
        State awaitDelivery = customerBehavior.createState("AwaitDelivery", State.Kind.RECEIVE);
        State enjoy = customerBehavior.createState("Enjoy", State.Kind.DO);
        enjoy.setEndState(true);
        customerBehavior.createTransition("OrderSent", sendOrder, awaitDelivery).setMessage(shop, order);
        customerBehavior.createTransition("DeliveryReceived", awaitDelivery, enjoy).setMessage(shop, delivery);

        SubjectBehavior shopBehavior = shop.createBaseBehavior("SBD_Shop");
        State awaitOrder = shopBehavior.createState("AwaitOrder", State.Kind.RECEIVE);
        State sendDelivery = shopBehavior.createState("SendDelivery", State.Kind.SEND);
        State done = shopBehavior.createState("Done", State.Kind.DO);
        done.setEndState(true);
        shopBehavior.createTransition("OrderReceived", awaitOrder, sendDelivery).setMessage(customer, order);
        shopBehavior.createTransition("DeliverySent", sendDelivery, done).setMessage(customer, delivery);
        // [/behaviors]

        // [save]
        doc.save(folder.resolve("order-process.owl"));      // RDF/XML, as the PASS tools write it
        doc.save(folder.resolve("order-process.ttl"));      // the same model in Turtle
        // [/save]

        // [read]
        PassDocument loaded = PassDocument.load(folder.resolve("order-process.owl"));
        for (PassProcessModel m : loaded.processModels()) {
            for (Subject subject : m.subjects()) {
                System.out.println("Subject " + subject.label().orElse("?")
                        + (subject.isStartSubject() ? " (start subject)" : ""));
                for (State state : subject.baseBehavior().orElseThrow().states()) {
                    System.out.println("  " + state.kind() + " state " + state.id().orElse("?")
                            + (state.isInitialState() ? " [initial]" : "")
                            + (state.isEndState() ? " [end]" : ""));
                    for (Transition t : state.outgoingTransitions()) {
                        System.out.println("    " + t.kind() + " -> " + t.target().flatMap(PassElement::id).orElse("?")
                                + t.messageType().flatMap(PassElement::label).map(l -> ", message " + l).orElse("")
                                + t.partner().flatMap(PassElement::label).map(l -> ", partner " + l).orElse(""));
                    }
                }
            }
        }
        // [/read]

        // [find]
        Subject found = loaded.elementById("Customer").flatMap(e -> e.as(Subject.class)).orElseThrow();
        found.labels().forEach((language, text) -> System.out.println(language + ": " + text));
        for (MessageExchange exchange : loaded.processModels().get(0).messageExchanges()) {
            System.out.println(exchange.messageType().flatMap(PassElement::label).orElse("?")
                    + " from " + exchange.sender().flatMap(PassElement::label).orElse("?")
                    + " to " + exchange.receiver().flatMap(PassElement::label).orElse("?"));
        }
        // [/find]

        // [validate]
        SubjectBehavior shopSbd = loaded.elementById("SBD_Shop").flatMap(e -> e.as(SubjectBehavior.class)).orElseThrow();
        State checkStock = shopSbd.createState("CheckStock", State.Kind.DO);   // not connected yet
        ValidationReport report = loaded.validate();
        System.out.println("conforms: " + report.conforms());
        for (ValidationIssue issue : report.issues()) {
            System.out.println(issue.severity() + " " + issue.rule() + ": " + issue.message());
        }
        // [/validate]

        // [fix]
        Transition orderReceived = loaded.elementById("OrderReceived").flatMap(e -> e.as(Transition.class)).orElseThrow();
        State sendDeliveryState = orderReceived.target().orElseThrow();
        orderReceived.setTarget(checkStock);
        shopSbd.createTransition("StockChecked", checkStock, sendDeliveryState);
        report = loaded.validate();
        System.out.println("conforms: " + report.conforms() + ", issues: " + report.issues().size());
        loaded.save(folder.resolve("order-process.owl"));
        // [/fix]

        // [snapshot]
        ProcessSnapshot snapshot = loaded.processModels().get(0).snapshot();
        for (SubjectSnapshot subject : snapshot.subjects()) {
            StateSnapshot state = subject.baseBehavior().orElseThrow().initialState().orElseThrow();
            StringBuilder path = new StringBuilder(subject.name() + ": " + state.name());
            while (!state.isEndState()) {
                TransitionSnapshot t = state.outgoingTransitions().get(0);
                if (t.isSend()) {
                    for (TransitionSnapshot receive : snapshot.matchingReceives(t)) {
                        System.out.println(t.messageType().orElseThrow().name() + " is received by "
                                + receive.behavior().orElseThrow().subject().orElseThrow().name()
                                + " in " + receive.source().orElseThrow().name());
                    }
                }
                state = t.target().orElseThrow();
                path.append(" -> ").append(state.name());
            }
            System.out.println(path);
        }
        // [/snapshot]
    }
}
