# alps.java.api

A Java library to load, inspect, edit and save **subject-oriented process models** in the PASS standard:
the [Standard PASS ontology](https://github.com/I2PM/Standard-PASS-Ontology), extended by the
[Abstract Layered PASS ontology (ALPS_ONT)](https://github.com/MatthesElstermann/ALPS_ONT).
It is the Java counterpart of [alps.net.api](https://github.com/I2PM/alps.net.api), built on
[Apache Jena](https://jena.apache.org/). The [counterparts](#related-projects) for Python, TypeScript, .NET and Rust offer
the same features and give the same results.

> **Version 1.2.0**, named after Standard PASS 1.1.0, which it implements together with ALPS 0.9.0 (unreleased changes: 0.9.1). It is a
> complete rebuild on Jena with a new API; the earlier code (a 2024 port of alps.net.api, never released) is in
> the git history under the tag `legacy-2024`. From 1.1.0 on, the packages `api`, `snapshot` and
> `vocab` keep their compatibility within a major version: minor versions only add. See
> [CHANGELOG.md](CHANGELOG.md).

**New to the library?** Three short tutorials:

1. [Getting started](docs/GETTING_STARTED.md): build, save, open, check and walk through a small model (15 minutes)
2. [Working together](docs/WORKING_TOGETHER.md): several people on one model, with files, git or a server (10 minutes)
3. [Checking and simulating](docs/CHECK_AND_SIMULATE.md): find the mistakes in a model from another tool, and how long
   the process takes (10 minutes)

## Features

- Load PASS models from RDF/XML (`.owl`, `.rdf`, `.xml`), JSON-LD (`.jsonld`, `.json`), Turtle (`.ttl`) and
  N-Triples (`.nt`), and save them in any of these formats. RDF/XML and JSON-LD are told apart by content, so an
  `.owl` file that Protégé saved as JSON-LD loads too.
- Plain Java interfaces for process models, ALPS layers, subjects, behaviors, states, transitions, transition
  conditions, message exchanges and message specifications. Applications never need to touch Jena.
- Kinds instead of class explosions: `subject.kind()` tells a fully specified subject from an interface
  subject, a guard or macro extension or a subject group; states, transitions, behaviors and layers work the same
  way. ALPS relations are covered: `extendedSubject()`, `implementedSubjects()`, `extendedLayers()`, guards.
- Editing that keeps the model consistent: create subjects, behaviors, states, transitions and messages; moving
  the initial state, re-targeting a transition or deleting an element updates every related statement.
- Generic access to any property by IRI (`value`, `setValue`, `related`, `addRelated`, `addType`) for everything
  without a typed method, such as SimpleSim values or 2D layout. The IRIs of all ontology terms are constants in
  `StandardPass` and `Alps`.
- Types are understood through the ontologies (class and property hierarchies), including subclasses defined
  inside a model file.
- Every link can be read from both ends: the inverse of each `owl:inverseOf` pair in the ontologies is inferred,
  so it does not matter whether a file states `hasSourceState` or `hasOutgoingTransition`, `belongsTo` or
  `contains`, `extends` or `isExtendedBy`. This also holds for the generic `related(...)`.
- A state can be a `DoState` and an initial and end state at the same time, as in real models.
- Models live in files or on a server: `PassDocument.open` and `save()` work the same with a file, a triple store
  (Apache Jena Fuseki, Oxigraph and others) or any web address, and never overwrite the changes of others.
- Merging: two edits of one model are combined, collisions reported; also as git's merge driver. A canonical Turtle
  form keeps git diffs small, and a content hash tells whether two files hold the same model.
- A command line to convert, compare and merge models without programming.
- Validation (`doc.validate()`) finds modelling mistakes and incomplete parts: missing or extra links, types the
  ontologies declare disjoint, links to the wrong kind of element, unreachable states and dead ends, sends
  without a matching receive. It runs only when asked, or on load or save if switched on.
- Nothing is lost: statements the library does not interpret (other tools' data, unknown types) are kept and
  written back unchanged.
- Tolerant loading: invalid IRIs written by some PASS tools (`...#[Test]_Model`, `.../SID 18`) are repaired
  and reported, or refused in strict mode. Values that do not match their datatype (such as a duration `P1DT`)
  are kept and reported.
- Few dependencies: Jena 6 (core, file formats and SHACL), plus SLF4J and Gson, which Jena uses anyway. The Standard
  PASS 1.1.0 and ALPS 0.9.1 ontologies are bundled, so no network access is needed.
- Safe with models from other people: files made to use up memory or to contact other computers are refused, see
  [SECURITY.md](SECURITY.md).

## Requirements

- Java 21 or later. Maven is not needed: the Maven Wrapper (`mvnw`, `mvnw.cmd`) downloads it on first use.

## Getting it

The release on GitHub has these files:

| File | For |
|---|---|
| `alps-java-api-1.2.0.jar` | Maven/Gradle projects (add Jena 6.3.0 and Gson yourself, or build with Maven as below) |
| `alps-java-api-1.2.0-all.jar` | Projects without a build tool: the library with all its dependencies in one jar |
| `alps-java-api-1.2.0-sources.jar`, `-javadoc.jar` | IDEs |
| `alps-sisi-1.2.0.jar`, `alps-sisi-1.2.0-cli.jar` | SiSi and the model check (see [sisi](sisi/README.md)); the `-cli` jar runs on its own |

The library logs through SLF4J and brings no logging backend. Without one, SLF4J prints a short notice once and
logs nothing; add `slf4j-simple` or any other backend to see the library's warnings (e.g. about repaired IRIs).

## Building

```sh
./mvnw package       # compiles, runs the tests, builds the jars in target/ (mvnw.cmd on Windows)
./mvnw install       # makes it available to your other Maven projects on this machine
```

To try the library on a folder of your own models (they are only read):

```sh
./mvnw test -Dtest=RealModelsSmokeTest -Dsurefire.failIfNoSpecifiedTests=false -Dalps.realModels=/path/to/models
```

This library is the reference of the conformance suite [alps.conformance](https://github.com/I2PM/alps.conformance),
which keeps the PASS libraries in all languages consistent. After a change, run the suite's generator with the new
jars (see its README): if the suite's expected results do not change, the library still conforms; if they do, the
change must also be made in the other libraries.

To use it from another Maven project after `./mvnw install`:

```xml
<dependency>
    <groupId>net.i2pm.alps</groupId>
    <artifactId>alps-java-api</artifactId>
    <version>1.2.0</version>
</dependency>
```

## Quick start

Step by step, with explanations: [Getting started](docs/GETTING_STARTED.md).

```java
import net.i2pm.alps.api.*;
import java.nio.file.Path;

// Open a model and look around
PassDocument doc = PassDocument.open("OrderProcess.owl");

for (PassProcessModel model : doc.processModels()) {
    System.out.println("Model " + model.label().orElse(model.iri()));
    for (Subject subject : model.subjects()) {
        System.out.println("  Subject " + subject.label().orElse("?")
                + (subject.isStartSubject() ? " (start)" : ""));
        for (SubjectBehavior behavior : subject.behaviors()) {
            for (State state : behavior.states()) {
                System.out.println("    " + state.kind() + " state " + state.label().orElse("?")
                        + (state.isInitialState() ? " [initial]" : "")
                        + (state.isEndState() ? " [end]" : ""));
            }
        }
    }
}

// Change something and save it back to where it came from
doc.processModels().get(0).setLabel("Order process", "en");
doc.save();

// Create a model from scratch and save it
PassDocument created = PassDocument.create("http://example.org/models/order");
PassProcessModel model = created.createProcessModel("OrderProcess");
ModelLayer base = model.createLayer("BaseLayer");
Subject customer = base.createSubject("Customer");
customer.setLabel("Customer", "en");
customer.setLabel("Kunde", "de");
customer.setStartSubject(true);
Subject shop = base.createSubject("Shop");
MessageSpecification order = base.createMessageSpecification("Order");

SubjectBehavior behavior = customer.createBaseBehavior("SBD_Customer");
State send = behavior.createState("SendOrder", State.Kind.SEND);   // the first state becomes the initial state
State done = behavior.createState("Done", State.Kind.DO);
done.setEndState(true);
Transition sent = behavior.createTransition("OrderSent", send, done);  // a send transition, from the source state
sent.setMessage(shop, order);   // fills the send condition and creates the Customer -> Shop message exchange
created.save(Path.of("order.owl"));
```

Lists of elements are sorted by IRI, the same in every PASS library (not the order of the process; sort them
yourself for another order). Elements are found by kind or by their `hasModelComponentID`:

```java
List<MessageExchange> exchanges = doc.elements(MessageExchange.class);
Optional<Subject> shop = doc.elementById("Shop", Subject.class);
```

### Editing

Elements are created by the element that will contain them (`model.createLayer`, `layer.createSubject`,
`subject.createBaseBehavior`, `behavior.createState`, `behavior.createTransition`), and the library writes the
statements the PASS tools write: an element created in a layer is listed in the layer and in its process model,
a transition gets a condition holding its message and partner, and so on.

Relations that PASS allows in two directions (`hasSourceState` and `hasOutgoingTransition`, `hasInitialState` and
`isInitialStateOf`, ...) are read from both. Changing or removing a link removes every form in which it was
stated (either direction, or a sub-property such as `containsBehavior` for `contains`), so a model never ends up
with two sources for one transition, or two initial states in one behavior. In the document, new links are
stated in one direction only, the one the PASS tools write.

Saving writes links in both directions by default: for `t hasSourceState s` the file also gets
`s hasOutgoingTransition t`, and so on for every inverse pair in the ontologies (`contains`/`belongsTo`,
`hasSender`/`hasOutgoingMessageExchange`, `extends`/`isExtendedBy`, ...). Tools and scripts that do not apply the
ontology then find every link from either end. This adds about 15-35% statements on real models. Inferred types
are not written, and saving is stable: a file saved this way, loaded and saved again, does not change. To write
exactly what the document holds, for example to keep a file identical to what another tool wrote:

```java
doc.save(Path.of("order.owl"), SaveOptions.defaults().linksAsStated());
```

`element.delete()` removes an element together with what only exists for it: a subject takes its behaviors (and
their states, transitions and conditions) and its message exchanges; a state takes its transitions; a message
specification takes its exchanges and payload descriptions. Elements still shared with something that remains
are kept, and every statement pointing to a deleted element is removed.

Properties without a typed method are reached by IRI; `StandardPass` and `Alps` hold the IRIs of all terms:

```java
state.value(Alps.hasSimpleSimDurationMeanValue);                   // Optional<String>, e.g. "PT5M"
state.setValue(Alps.hasSimpleSimDurationMeanValue, "PT10M", "http://www.w3.org/2001/XMLSchema#dayTimeDuration");
subject.related(Alps.hasCommunicationChannel);                     // List<PassElement>
behavior.addRelated(StandardPass.hasEndState, state);              // a link; its inverse is read automatically
state.addType(modelNs + "Category_Approval");                      // e.g. a class the model file defines
```

The constants are named like the ontology terms, including their spelling (`DataObjectListDefintion`), so they
always match the files.

Not covered by typed methods yet: data definitions and data mappings, input pool constraints, communication
channels and restrictions, passive object lifecycles, SimpleSim and 2D layout values (all readable and writable
through the generic access above). Models in the pre-1.0 PASS vocabulary (`FullySpecifiedSingleSubject`,
`StandardTransition`, ...) load, but their elements are not recognized by kind.

### Validation

`doc.validate()` checks the document and returns a `ValidationReport`. It never changes the model.

```java
ValidationReport report = doc.validate();
if (!report.conforms()) {                       // conforms: no errors (warnings are allowed)
    for (ValidationIssue issue : report.errors()) {
        System.out.println(issue);              // ERROR [send-transition-condition] Transition 'T1': ...
        issue.element(doc);                     // the element it is about
    }
}
report.countByRule();                           // {state-dead-end=2, ...}
```

Each finding has a severity (`ERROR`: breaks a rule of PASS/ALPS, `WARNING`: probably a mistake or incomplete,
`INFO`: unusual but may be intended), a stable rule ID, its group of checks, the element and a message. The
checks run on the model with inferences, so a link counts in whichever direction it is stated. The groups:

| Group | What it checks | Examples of rules |
|---|---|---|
| `STRUCTURE` | What an element must have, and how many, following the ontologies' restrictions read strictly (SHACL shapes in [`pass-shapes.ttl`](src/main/resources/net/i2pm/alps/validation/pass-shapes.ttl)); classes in the PASS or ALPS namespace that the ontologies do not define | `transition-source`, `send-transition-condition`, `receive-condition-sender`, `exchange-message-type`, `unknown-class` |
| `CONTRADICTIONS` | Types declared disjoint on one element | `disjoint-types` (a send state that is an end state) |
| `LINK_TYPES` | Links to the wrong kind of element, judged by the properties' ranges; links to elements not in the document | `link-target-kind`, `link-target-missing` |
| `BEHAVIOR` | Inside each behavior | `state-unreachable`, `state-dead-end`, `behavior-without-initial-state`, `send-state-transition` |
| `INTERACTION` | Between subjects | `send-without-receive`, `receive-without-send`, `condition-exchange-mismatch`, `exchange-unused` |

Validation runs only when `validate()` is called, unless switched on for loading or saving:

```java
// Choose checks, rules and severities
doc.validate(ValidationOptions.defaults().without(Check.INTERACTION).disable("state-dead-end")
        .minimumSeverity(Severity.WARNING));

// Validate on loading, and give the document these options for later validate() calls
PassDocument doc = PassDocument.load(file, LoadOptions.defaults()
        .validation(ValidationOptions.defaults().validateOnLoad().onReport(r -> System.out.println(r))));

// Validate before saving and refuse to save a model with errors (nothing is written then)
doc.setValidationOptions(ValidationOptions.defaults().rejectSaveWithErrors());

// Switch validation off
doc.setValidationOptions(ValidationOptions.off());
```

The rules were calibrated on the Visio add-in's test models, the reference models and Text-to-PASS outputs (26
models, about 2 seconds in total). What they report there: models in the pre-1.0 vocabulary and classes that
exist in no ontology version (`unknown-class`), a receive condition without a sender, a transition whose target
does not exist, and unreachable states, dead ends and unmatched messages in some `[Verif]` models. Two rules are only `INFO` because the tools
do not write the information yet: `model-without-start-subject` and `link-target-missing` for function
specifications. The shapes file can also be used without this library, with any SHACL validator, on a file
saved with links in both directions.

### Canonical Turtle for git, content hash and command line

`RdfFormat.CANONICAL_TURTLE` writes a model as Turtle in a fixed form: one statement per line, sorted, with fixed
prefixes and names for blank nodes computed from their content. Every PASS library writes exactly the same text for
the same model, whatever format and statement order it was loaded from. A change to a model is a change of single
lines, so git shows readable diffs and merges rarely conflict for no reason. The form is ordinary Turtle: every tool
reads it, and so does `PassDocument.load` (as `.ttl`).

```java
doc.save(Path.of("order.ttl"), RdfFormat.CANONICAL_TURTLE);
doc.contentHash();   // SHA-256 of the canonical form: equal models have equal hashes, in every PASS library
```

The rules are specified in alps.conformance's [FORMAT.md](https://github.com/I2PM/alps.conformance/blob/main/FORMAT.md).
Blank nodes must form trees (each is used at most once), as in all models seen so far, and language tags must be ones
Turtle can write (not `en_US`, which RDF/XML allows); otherwise the canonical form and the hash are refused, so the
form is always Turtle that can be read back. The `-all` jar is also a command line:

```sh
java -jar alps-java-api-1.2.0-all.jar convert order.owl order.ttl --format canonical
java -jar alps-java-api-1.2.0-all.jar convert order.ttl order.owl          # format from the extension
java -jar alps-java-api-1.2.0-all.jar hash order.owl order.ttl             # the same hash for both
```

### Files, and other places

`PassDocument.open` opens a model from the place where it is stored, and `save()` writes it back there:

```java
PassDocument doc = PassDocument.open("order.ttl");   // a file path or file: URI, e.g. from a configuration file
// ... edit ...
doc.save();
```

`save()` never overwrites the work of others. If the stored model has changed since it was opened, it writes nothing
and throws a `ConcurrentChangeException`; `mergeWithStored()` then combines both versions (see
[below](#merging-models-and-git)):

```java
try {
    doc.save();
} catch (ConcurrentChangeException e) {
    PassMerge.Result r = doc.mergeWithStored();      // my changes + what is stored now
    if (r.clean()) r.merged().save();                // otherwise look at r.conflicts() first
}
```

Without changes (`hasUnsavedChanges()`), `save()` leaves the file alone. `.ttl` files are written in canonical Turtle,
the form made for git. `doc.saveAs(ModelLocation.file(path))` moves a document to another place, replacing what is
there; `doc.save(path)` writes a copy. For files, the check and the writing are two steps, so a change in the very
moment between them goes unnoticed.

#### On a server

The location can also be the address of a model on a server; nothing else in the program changes:

```java
PassDocument doc = PassDocument.open("https://server/dataset/data?graph=http%3A%2F%2Fexample.org%2Forder");
```

This is a named graph of a triple store that speaks the SPARQL 1.1 Graph Store Protocol, such as
[Apache Jena Fuseki](https://jena.apache.org/documentation/fuseki2/) or [Oxigraph](https://github.com/oxigraph/oxigraph)
(both are tested). `HttpLocation.graph` builds the address, and takes a login if the server wants one:

```java
HttpLocation order = HttpLocation.graph("https://server/dataset/data", "http://example.org/order")
        .credentials(Credentials.basic(user, password));      // or Credentials.bearer(token)
PassDocument doc = PassDocument.open(order);
```

Any other web address of a model file works too; saving needs a server that accepts `PUT` there.

- **Changes of others** are noticed as with files: the library compares the model's content before writing. If the
  server sends an `ETag`, the write is bound to exactly that state; Fuseki and Oxigraph send none, so a change in the
  very moment between the check and the writing goes unnoticed.
- **Logins** are sent over HTTPS only, or to your own computer, and never to another address the server points to. They
  do not belong into the address. `Credentials` can also be implemented, to ask the user or renew a token.
- **Values** may come back written differently: Fuseki's database and Oxigraph store `007` as `7`; Oxigraph also stores
  `PT0H30M` as `PT30M` and `xsd:positiveInteger` as `xsd:integer`. The library does not take that for a change.

Other kinds of storage, such as a database, are added by implementing `ModelLocation`: a name, a format, and methods
that read and write a model as bytes with a revision. The rest of the program stays the same.

### Merging models, and git

`PassMerge.threeWay(base, ours, theirs)` combines two edits of one model: what either side added or removed is added
or removed, compared statement by statement (the direction of a link, the file format and the statement order do not
matter). Where the edits collide, it reports conflicts:

- `VALUE`: both sides changed a value that can only have one, differently (a label in one language, a transition's
  target, a behavior's initial state, a duration, ...);
- `DELETED`: one side deleted an element the other side changed;
- `INVALID`: the merged model has a validation error neither side had.

```java
PassMerge.Result r = PassMerge.threeWay(base, ours, theirs);
r.conflicts().forEach(System.out::println);   // VALUE <...#Customer> <...#hasModelComponentLabel> @en | base: ... | ours: ... | theirs: ...
r.merged().save(Path.of("model.ttl"), RdfFormat.CANONICAL_TURTLE);
```

The `merge` command makes this git's merge driver for PASS models. Keep the models in canonical Turtle (`.ttl`) and
tell git about the driver:

```sh
# .gitattributes in the repository
*.ttl text eol=lf merge=pass

# once per clone (or in ~/.gitconfig)
git config merge.pass.name "PASS model merge"
git config merge.pass.driver "java -jar /path/to/alps-java-api-1.2.0-all.jar merge %O %A %B --path %P"
```

`git merge` and `git pull` then merge models statement by statement. With conflicts, git marks the file as
conflicted; the file holds the merged model with both values and lists the conflicts in comments at the top. Fix it in
any tool, save, and `git add` it. Merge buttons on GitHub or GitLab do not run merge drivers: merge such branches
locally. The rules are specified in alps.conformance's
[FORMAT.md](https://github.com/I2PM/alps.conformance/blob/main/FORMAT.md), the same in every PASS library.

### Snapshots for runtime use

`model.snapshot()` copies a process model into immutable plain Java objects that point to each other directly:
no RDF, no inference, no lookups. This is meant for programs that read a model many times, such as a workflow
engine or a simulator.

```java
ProcessSnapshot snap = model.snapshot();
for (SubjectSnapshot subject : snap.startSubjects()) {
    StateSnapshot state = subject.baseBehavior().orElseThrow().initialState().orElseThrow();
    for (TransitionSnapshot t : state.outgoingTransitions()) {
        t.kind();          // DO, SEND, RECEIVE, TIME, ...
        t.messageType();   // for send/receive: the message specification
        t.partner();       // the receiver or sender
        t.timeoutDuration();
        t.target();
    }
}
snap.matchingReceives(sendTransition);   // where a sent message can be received
```

A snapshot holds subjects, behaviors, states, transitions (with what their conditions say), message
specifications and message exchanges, each with its ID, labels, comment, types and all literal values (such as
SimpleSim values). Layers are flattened. Lists are sorted by IRI, so the same model always gives the same order.
A snapshot does not follow later changes to the document; take a new one after editing. It can be shared
between threads.

On the 09 reference model (152 elements), taking a snapshot takes about 120 ms, and walking all states and
transitions about 13 µs, compared with about 5 ms through the live views.

### Invalid IRIs

Some PASS tools write IRIs that are not valid, such as `...Zeichenblatt-1#[Test]_Model` or `.../SID 18`.
By default the library repairs them by percent-encoding only the offending characters (`SID 18` becomes
`SID%2018`, `[` becomes `%5B`). Valid IRIs are never changed, and the same invalid IRI is always repaired the
same way, so repaired IRIs stay stable across loads. Saving writes the repaired IRIs.
`hasModelComponentID` values are not affected.

```java
// See what was repaired (line, original IRI, repaired IRI, number of occurrences)
doc.loadIssues().forEach(issue -> System.out.println(issue.message()));

// Be notified while loading
PassDocument.load(file, LoadOptions.defaults().onIssue(issue -> log.warn(issue.message())));

// Refuse such files instead; the exception lists every invalid IRI with its line number
PassDocument.load(file, LoadOptions.defaults().strict());
```

The repair applies to RDF/XML and JSON-LD, the formats the PASS tools write, with the same rules for both: the
same invalid IRI gets the same repaired IRI in either format. Only IRIs are changed, never literal values. In
JSON-LD, line numbers point to the first occurrence of the invalid IRI in the source.

### Invalid values

Some tools write values that do not match their datatype, for example the durations `P1DT` or
`PT5M2,4S` (decimal comma) as `xsd:dayTimeDuration`. Such values are kept unchanged, so saving writes them back
as they were, but each distinct value is reported in `loadIssues()` with the kind `LITERAL_INVALID`, its line,
datatype, property and element:

```
line 788: invalid value "P1DT" for xsd:dayTimeDuration in hasSimpleSimDurationMeanValue of <...#SBD_5_DoState_1056> (5 occurrences)
```

They never stop loading, not even in strict mode, because the file can still be read; applications that
compute with these values should check the issues. Typed accessors such as `Subject.maximumInstances()` return an
empty result for an invalid value instead of failing.

## Design

The library is organized in layers:

| Package | Purpose |
|---|---|
| `net.i2pm.alps.api` | The public API: plain Java interfaces, no Jena types. Start with `PassDocument`. |
| `net.i2pm.alps.vocab` | The IRIs of every class and property of the bundled ontologies as `String` constants (`StandardPass`, `Alps`), generated from the ontology files. |
| `net.i2pm.alps.core` | Internal: the implementation. A `GraphDocument` keeps the model as a Jena graph; element objects are thin views on it. `core.vocab` has the same terms as Jena resources. |
| `net.i2pm.alps.snapshot` | Immutable plain-Java copies of a model for fast runtime use, e.g. in a workflow engine. Built through the API only; no Jena. |

Principles:

- **The graph is the single source of truth.** Changes through any element view are immediately visible
  through all others, and saving writes the document's statements (by default with the reverse direction of
  links added, see Editing).
- **Reading uses inference, writing does not.** Reads go through inference over the bundled ontologies (class
  and property hierarchies as in RDFS, without domain and range, plus inverse properties), so
  `subject.isFullySpecified()` or `element.hasType(...)` respect the class hierarchy and links read from both
  ends. Other inferred statements (types, super-properties) are never saved.
- **The API hides the storage.** Because applications only see the interfaces, the graph could later live
  somewhere else (for example in a remote triple store) without changing application code.

### Direct access to Jena

`PassDocument.load` and `create` return a `net.i2pm.alps.core.GraphDocument`. Its `rawModel()` (the document's own
statements) and `model()` (with inferences) give direct access to the Jena graph, e.g. for SPARQL queries. These
two methods are the only part of `core` that keeps its compatibility; everything else there is internal and may
change in any release.

### Updating the ontologies

The ontology files live in `src/main/resources/net/i2pm/alps/ontology/`. After replacing one, update the file
names in `Ontologies` and `VocabGenerator` and regenerate the vocabulary classes (`vocab` and `core.vocab`) with
`net.i2pm.alps.tools.VocabGenerator` (in the test sources).

## SiSi

The folder [`sisi`](sisi/README.md) holds a port of the Visio add-in's SiSi (SimpleSim) model check and simulation
to this library, as a separate Maven project (`alps-sisi`, version 1.2.0, released together with the library). It
is verified against Visio SiSi, and its results are the reference for the SiSi ports of the other PASS libraries
(the conformance suite); the release includes `alps-sisi-1.2.0-cli.jar`, which runs with
`java -jar alps-sisi-1.2.0-cli.jar model.owl`.

## Related projects

- [Standard PASS ontology](https://github.com/I2PM/Standard-PASS-Ontology)
- [ALPS_ONT](https://github.com/MatthesElstermann/ALPS_ONT), the Abstract Layered PASS ontology
- [alps.conformance](https://github.com/I2PM/alps.conformance), the shared conformance suite: models, editing
  scenarios and this library's results for them, which every PASS library must reproduce exactly
- The counterparts with the same features and results, SiSi included, all version 1.2.0:
  [alps.python.api](https://github.com/I2PM/alps.python.api) (Python),
  [alps.typescript.api](https://github.com/I2PM/alps.typescript.api) (TypeScript, Node.js and browsers),
  [alps.net.api](https://github.com/I2PM/alps.net.api) (.NET; the 0.9.x library this project started from is on the
  branch `0.9.x`) and [alps.rust.api](https://github.com/I2PM/alps.rust.api) (Rust)

## License

MIT, see [LICENSE](LICENSE).
