# Working together on a model

This tutorial shows how several people, or several programs, work on one PASS model without losing each other's
changes: with files, with git, and with a model on a server. It takes about 10 minutes and builds on
[Getting started](GETTING_STARTED.md). The complete program is
[WorkingTogether.java](../examples/WorkingTogether.java); a test runs it on every build.

The same tutorial exists for the other PASS libraries, with the same model and the same output:
[Python](https://github.com/I2PM/alps.python.api/blob/main/docs/WORKING_TOGETHER.md),
[TypeScript](https://github.com/I2PM/alps.typescript.api/blob/main/docs/WORKING_TOGETHER.md),
[C#](https://github.com/I2PM/alps.net.api/blob/main/v2/docs/WORKING_TOGETHER.md) and
[Rust](https://github.com/I2PM/alps.rust.api/blob/main/docs/WORKING_TOGETHER.md).

Run it with the same jar as in *Getting started*; it writes its files into the current folder:

```sh
java -cp alps-java-api-1.2.0-all.jar WorkingTogether.java
```

## 1. A model to share

A customer sends an order and is done. `saveAs` stores the document at a **location**, here a file:

<!-- snippet: setup -->
```java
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
```

A `.ttl` file is written in *canonical Turtle*: one statement per line, sorted. Every PASS library writes exactly the
same text for the same model, so changes stay small and easy to compare.

## 2. Two people open it

Anna and Ben open the same file. Ben adds a German label and saves; `save()` writes the model back to where it was
opened:

<!-- snippet: open -->
```java
PassDocument anna = PassDocument.open(file);
PassDocument ben = PassDocument.open(file);

ben.elementById("Customer", Subject.class).orElseThrow().setLabel("Kunde", "de");
ben.save();
System.out.println("Ben: saved");
```

```text
Ben: saved
```

## 3. Nobody's work is overwritten

Anna doesn't know about Ben's change. She adds a state *Pay* between sending the order and the end, and saves too:

<!-- snippet: conflict -->
```java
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
```

```text
Anna: not saved, someone else was faster
```

`save()` noticed that the file is no longer the one Anna opened. It wrote nothing, and Anna's document still has her
changes.

## 4. Merge both changes

`mergeWithStored()` combines Anna's changes with what is stored now. What either of them added or removed is added or
removed. There is no conflict, because they changed different things, so Anna can save the merged document:

<!-- snippet: merge -->
```java
PassMerge.Result merge = anna.mergeWithStored();
System.out.println("Anna: merged, conflicts: " + merge.conflicts().size());
anna = merge.merged();
anna.save();

PassDocument now = PassDocument.open(file);
System.out.println("labels: " + now.elementById("Customer", Subject.class).orElseThrow().labels().values());
System.out.println("states: " + now.elementById("SBD_Customer", SubjectBehavior.class).orElseThrow().states()
        .stream().map(s -> s.id().orElse("?")).toList());
```

```text
Anna: merged, conflicts: 0
labels: [Kunde, Customer]
states: [Done, Pay, SendOrder]
```

Continue with the merged document afterwards: it knows the state that is stored now.

## 5. When both change the same thing

Now both change the English label, each in their own way. That needs a decision:

<!-- snippet: collision -->
```java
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
```

```text
VALUE: base: "Customer"@en | ours: "Client"@en | theirs: "Buyer"@en
now: Client
```

The conflict shows what the label was before (`base`), what Anna made of it (`ours`) and what is stored (`theirs`).
The merged document holds both labels until someone decides; setting the label replaces them.

There are three kinds of conflicts:

- `VALUE`: both changed something that can only have one value: a label in one language, the target of a transition,
  the initial state of a behavior, a duration.
- `DELETED`: one deleted an element that the other changed.
- `INVALID`: the merged model breaks a rule of PASS that neither version broke.

## 6. The same model in another format

A model keeps its **content hash**, whatever format it is saved in. Two files with the same hash hold the same model:

<!-- snippet: hash -->
```java
anna.save(file.resolveSibling("order-process.owl"));
PassDocument copy = PassDocument.load(file.resolveSibling("order-process.owl"));
System.out.println("same content: " + copy.contentHash().equals(anna.contentHash()));
```

```text
same content: true
```

## 7. With git

Keep the model as a `.ttl` file in a git repository: then you have its whole history, and every change is a few
readable lines. The library is also git's merge driver for PASS models. Add this line to the file `.gitattributes`
in the repository:

```text
*.ttl text eol=lf merge=pass
```

and tell git once, on each computer, how to merge:

```sh
git config --global merge.pass.driver "java -jar /path/to/alps-java-api-1.2.0-all.jar merge %O %A %B --path %P"
```

From then on, `git merge` and `git pull` merge models as in steps 4 and 5. If there is a conflict, git marks the file
as usual; the conflicts are listed in comments at its top. Fix the model in any tool, save it, and `git add` it. The
merge button on GitHub or GitLab does not use merge drivers, so merge such branches on your computer.

The same jar converts models that are not in Turtle yet:

```sh
java -jar alps-java-api-1.2.0-all.jar convert model.owl model.ttl --format canonical
```

## 8. On a server

A model can also live on a server that everyone works with: a *triple store* such as
[Apache Jena Fuseki](https://jena.apache.org/documentation/fuseki2/) or
[Oxigraph](https://github.com/oxigraph/oxigraph). Only the location changes; opening, saving, noticing changes and
merging work as with the file above:

<!-- snippet: server -->
```java
HttpLocation location = HttpLocation.graph("https://example.org/models/data", "http://example.org/order")
        .credentials(Credentials.basic(user, password));
doc.saveAs(location);                                   // put the model there
PassDocument shared = PassDocument.open(location);      // and from now on work as with a file
shared.save();
```

Without a login, the address alone is enough, for example from a configuration file:
`PassDocument.open("https://example.org/models/data?graph=http%3A%2F%2Fexample.org%2Forder")`. To try it on your own
computer, start Oxigraph with `oxigraph serve` and use `http://localhost:7878/store`.

## The complete output

<!-- output -->
```text
Ben: saved
Anna: not saved, someone else was faster
Anna: merged, conflicts: 0
labels: [Kunde, Customer]
states: [Done, Pay, SendOrder]
VALUE: base: "Customer"@en | ours: "Client"@en | theirs: "Buyer"@en
now: Client
same content: true
```

## Where to go next

- [Checking and simulating a model](CHECK_AND_SIMULATE.md): find the mistakes in a model from another tool, and how long
  the process takes.
- The README on [files and servers](../README.md#files-and-other-places) and on
  [merging](../README.md#merging-models-and-git).
