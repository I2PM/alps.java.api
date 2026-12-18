# Getting started with alps.java.api

This tutorial builds a small PASS process model in code, saves it, loads it again, reads and changes it, checks it
for mistakes and walks through it the way a workflow engine would. It takes about 15 minutes. The complete program
is [GettingStarted.java](../src/test/java/net/i2pm/alps/examples/GettingStarted.java). A test runs it on every
build, so the code and the output shown here are always up to date.

The same tutorial exists for the other PASS libraries, with the same model and the same output:
[Python](https://github.com/I2PM/alps.python.api/blob/main/docs/GETTING_STARTED.md),
[TypeScript](https://github.com/I2PM/alps.typescript.api/blob/main/docs/GETTING_STARTED.md),
[C#](https://github.com/I2PM/alps.net.api/blob/main/v2/docs/GETTING_STARTED.md) and
[Rust](https://github.com/I2PM/alps.rust.api/blob/main/docs/GETTING_STARTED.md).

## 1. Get the library

You need Java 21 or later. The quickest way needs no build tool: download `alps-java-api-1.1.1-all.jar` from the
[release](https://github.com/I2PM/alps.java.api/releases/tag/v1.1.1), save the program as `GettingStarted.java`
and run it directly from its source:

```sh
java -cp alps-java-api-1.1.1-all.jar GettingStarted.java
```

In a Maven project, build and install the library as described in the [README](../README.md#building) and add the
dependency `net.i2pm.alps:alps-java-api:1.1.1`. Everything below is in the packages `net.i2pm.alps.api` and
`net.i2pm.alps.snapshot`.

## 2. The parts of a PASS model

A PASS model describes a process as **subjects** (the actors, such as a customer and a shop) that exchange
**messages**. Each subject has a **behavior**: **states** connected by **transitions**. There are three main kinds of
states: in a *send* state the subject sends a message, in a *receive* state it waits for one, and in a *do* state it
does something on its own.

In the library, these parts contain each other:

```
PassDocument                  a file
└─ PassProcessModel           a process
   └─ ModelLayer              a layer of the model (ALPS); simple models have one
      ├─ Subject              an actor
      │  └─ SubjectBehavior   what the subject does
      │     ├─ State
      │     └─ Transition     from one state to another
      ├─ MessageSpecification a kind of message
      └─ MessageExchange      who sends which message to whom
```

Every element is created by the element that contains it, and every element has an ID (`hasModelComponentID`)
that you choose when you create it.

## 3. Create a model

A customer orders something from a shop, and the shop delivers it. First the document, the model, its layer, the two
subjects and the two kinds of message:

<!-- snippet: create -->
```java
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
```

The base IRI (`http://example.org/order`) names the model on the web; each element gets an IRI made of it and the ID.
Labels are the names that people see, in as many languages as you like. The start subject is the one that begins
the process.

Then the behaviors. The customer sends the order, waits for the delivery and is done; the shop waits for an order,
sends the delivery and is done:

<!-- snippet: behaviors -->
```java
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
```

A transition gets its kind from its source state: leaving a send state, it is a send transition.
`setMessage(partner, message)` says what is sent or received and with whom. It also creates the matching message
exchange (such as "Customer sends Order to Shop"), so you never write those by hand.

## 4. Save it

<!-- snippet: save -->
```java
doc.save(folder.resolve("order-process.owl"));      // RDF/XML, as the PASS tools write it
doc.save(folder.resolve("order-process.ttl"));      // the same model in Turtle
```

The format is taken from the file extension: `.owl`, `.rdf` and `.xml` for RDF/XML, `.ttl` for Turtle, `.jsonld` for
JSON-LD and `.nt` for N-Triples. The `.owl` file opens in the other PASS tools, such as the
[Visio add-in](https://github.com/I2PM/ALPS-Visio-Add-In).

## 5. Load a model and read it

Loading works the same for any of the formats. This walks through every subject, its states and their transitions:

<!-- snippet: read -->
```java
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
```

```text
Subject Customer (start subject)
  RECEIVE state AwaitDelivery
    RECEIVE -> Enjoy, message Delivery, partner Shop
  DO state Enjoy [end]
  SEND state SendOrder [initial]
    SEND -> AwaitDelivery, message Order, partner Shop
Subject Shop
  ...
```

Values that a model may lack are `Optional`s: a subject without a label, a transition without a target. `label()`
gives the English label if there is one, else the label without a language, else the first one.

Lists of elements are sorted by IRI, here by ID: the same order every time and in every PASS library, but not the
order of the process. Sort them yourself if you need another order, for example by label. To follow the process,
start at the initial state and follow the transitions, as in step 9.

## 6. Find elements

Every element can be found by its ID. `as(...)` gives it the type you expect:

<!-- snippet: find -->
```java
Subject found = loaded.elementById("Customer").flatMap(e -> e.as(Subject.class)).orElseThrow();
found.labels().forEach((language, text) -> System.out.println(language + ": " + text));
for (MessageExchange exchange : loaded.processModels().get(0).messageExchanges()) {
    System.out.println(exchange.messageType().flatMap(PassElement::label).orElse("?")
            + " from " + exchange.sender().flatMap(PassElement::label).orElse("?")
            + " to " + exchange.receiver().flatMap(PassElement::label).orElse("?"));
}
```

```text
de: Kunde
en: Customer
Delivery from Shop to Customer
Order from Customer to Shop
```

The two message exchanges were created by `setMessage` in step 3. `loaded.elements(Subject.class)` lists all
elements of one kind.

## 7. Check the model for mistakes

Suppose the shop should check its stock before it delivers. Add the new state, but don't connect it yet, and
validate the model:

<!-- snippet: validate -->
```java
SubjectBehavior shopSbd = loaded.elementById("SBD_Shop").flatMap(e -> e.as(SubjectBehavior.class)).orElseThrow();
State checkStock = shopSbd.createState("CheckStock", State.Kind.DO);   // not connected yet
ValidationReport report = loaded.validate();
System.out.println("conforms: " + report.conforms());
for (ValidationIssue issue : report.issues()) {
    System.out.println(issue.severity() + " " + issue.rule() + ": " + issue.message());
}
```

```text
conforms: true
WARNING state-dead-end: State 'CheckStock': has no outgoing transition and is not an end state
WARNING state-unreachable: State 'CheckStock': cannot be reached from the initial state of its behavior
INFO behavior-priority: SubjectBehavior 'SBD_Customer': A behavior should have exactly one priority number
INFO behavior-priority: SubjectBehavior 'SBD_Shop': A behavior should have exactly one priority number
```

Each finding has a severity, a rule name and a message:

- `ERROR`: the model breaks a rule of PASS, for example a state that is both a send state and an end state. A model
  *conforms* if it has no errors.
- `WARNING`: probably a mistake, or something unfinished, like the new state here.
- `INFO`: unusual, but it may be intended. Here: the behaviors have no priority number, which only matters for models
  with several behaviors per subject.

Validation only reads the model; it never changes it. The [README](../README.md#validation) shows how to choose
checks, switch rules off, and validate automatically on loading or saving.

## 8. Change the model

Now connect the new state: the transition `OrderReceived` leads to it instead, and a new transition leads on to
sending the delivery. Then validate again and save:

<!-- snippet: fix -->
```java
Transition orderReceived = loaded.elementById("OrderReceived").flatMap(e -> e.as(Transition.class)).orElseThrow();
State sendDeliveryState = orderReceived.target().orElseThrow();
orderReceived.setTarget(checkStock);
shopSbd.createTransition("StockChecked", checkStock, sendDeliveryState);
report = loaded.validate();
System.out.println("conforms: " + report.conforms() + ", issues: " + report.issues().size());
loaded.save(folder.resolve("order-process.owl"));
```

```text
conforms: true, issues: 2
```

The two warnings are gone; the two `INFO` findings remain. Changes keep the model consistent: `setTarget` replaces
the old target in every form the file states it, and `element.delete()` removes an element with everything that only
exists for it (a deleted state takes its transitions along, a deleted subject its behaviors and message exchanges).

## 9. Walk through the process

A program that reads a model many times, such as a workflow engine or a simulator, takes a **snapshot**: an
immutable copy of the model as plain Java objects that point to each other directly. This starts each subject at its
initial state and follows the transitions to the end. For each message sent on the way, it also finds where the
message is received:

<!-- snippet: snapshot -->
```java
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
```

```text
Order is received by Shop in AwaitOrder
Customer: SendOrder -> AwaitDelivery -> Enjoy
Delivery is received by Customer in AwaitDelivery
Shop: AwaitOrder -> CheckStock -> SendDelivery -> Done
```

`name()` is the element's ID. Here every state has one way out, so the walk takes the first transition; a real engine
would choose among them. A snapshot does not follow later changes to the document: take a new one after editing.

## The complete output

<!-- output -->
```text
Subject Customer (start subject)
  RECEIVE state AwaitDelivery
    RECEIVE -> Enjoy, message Delivery, partner Shop
  DO state Enjoy [end]
  SEND state SendOrder [initial]
    SEND -> AwaitDelivery, message Order, partner Shop
Subject Shop
  RECEIVE state AwaitOrder [initial]
    RECEIVE -> SendDelivery, message Order, partner Customer
  DO state Done [end]
  SEND state SendDelivery
    SEND -> Done, message Delivery, partner Customer
de: Kunde
en: Customer
Delivery from Shop to Customer
Order from Customer to Shop
conforms: true
WARNING state-dead-end: State 'CheckStock': has no outgoing transition and is not an end state
WARNING state-unreachable: State 'CheckStock': cannot be reached from the initial state of its behavior
INFO behavior-priority: SubjectBehavior 'SBD_Customer': A behavior should have exactly one priority number
INFO behavior-priority: SubjectBehavior 'SBD_Shop': A behavior should have exactly one priority number
conforms: true, issues: 2
Order is received by Shop in AwaitOrder
Customer: SendOrder -> AwaitDelivery -> Enjoy
Delivery is received by Customer in AwaitDelivery
Shop: AwaitOrder -> CheckStock -> SendDelivery -> Done
```

## Where to go next

- **Your own models.** Load a model from the Visio add-in or another PASS tool with `PassDocument.load(path)` and
  print it as in step 5. Models with several layers, extensions and interface subjects are described in the
  [README](../README.md#features).
- **Everything else in a model.** Properties without a typed method, such as SimpleSim values or the 2D layout, are
  read and written by IRI: `state.value(Alps.hasSimpleSimDurationMeanValue)`, `state.setValue(...)`,
  `subject.related(...)`. See [Editing](../README.md#editing).
- **Simulation and the model check.** [alps-sisi](../sisi/README.md) computes times, chances and costs (SimpleSim)
  and runs the model check of the Visio add-in.
- **Files from other tools.** Invalid IRIs and values are repaired or kept and reported, see
  [Invalid IRIs](../README.md#invalid-iris).
