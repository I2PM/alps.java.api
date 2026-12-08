# alps.java.api

A Java library to load, inspect, edit and save **subject-oriented process models** in the PASS standard:
the [Standard PASS ontology](https://github.com/I2PM/Standard-PASS-Ontology), extended by the
[Abstract Layered PASS ontology (ALPS_ONT)](https://github.com/MatthesElstermann/ALPS_ONT).
It is the Java counterpart of [alps.net.api](https://github.com/I2PM/alps.net.api), built on
[Apache Jena](https://jena.apache.org/).

> **Status: rebuild in progress (0.1.0-SNAPSHOT).** The core is being rebuilt from scratch to use Jena's
> ontology support instead of plain triple handling. The API is not stable yet and no release has been
> published. The previous implementation (a 2024 port of alps.net.api) is kept for reference in
> [`legacy/`](legacy/) and is no longer built.

## Features

- Load PASS models from RDF/XML (`.owl`, `.rdf`, `.xml`), JSON-LD (`.jsonld`, `.json`), Turtle (`.ttl`) and
  N-Triples (`.nt`), and save them in any of these formats. RDF/XML and JSON-LD are told apart by content, so an
  `.owl` file that Protégé saved as JSON-LD loads too.
- Plain Java interfaces for process models, ALPS layers, subjects, behaviors, states, transitions, message
  exchanges and message specifications. Applications never need to touch Jena.
- Types are understood through the ontologies (RDFS inference), including subclasses defined inside a model
  file. A state can be a `DoState` and an initial and end state at the same time, as in real models.
- Nothing is lost: statements the library does not interpret (other tools' data, unknown types) are kept and
  written back unchanged.
- Tolerant loading: invalid IRIs written by some PASS tools (`...#[Test]_Model`, `.../SID 18`) are repaired
  and reported, or refused in strict mode. Values that do not match their datatype (such as a duration `P1DT`)
  are kept and reported.
- Few dependencies: Jena 6 (core and file formats), plus SLF4J and Gson, which Jena uses anyway. The Standard
  PASS 1.1.0 and ALPS 0.9.0 ontologies are bundled, so no network access is needed.

## Requirements

- Java 21 or later
- Maven 3.9 to build

## Building

```sh
mvn package          # compiles, runs the tests, builds target/alps-java-api-0.1.0-SNAPSHOT.jar
mvn install          # makes it available to your other Maven projects on this machine
```

To try the library on a folder of your own models (they are only read):

```sh
mvn test -Dtest=RealModelsSmokeTest -Dsurefire.failIfNoSpecifiedTests=false -Dalps.realModels=/path/to/models
```

To use it from another Maven project after `mvn install`:

```xml
<dependency>
    <groupId>net.i2pm.alps</groupId>
    <artifactId>alps-java-api</artifactId>
    <version>0.1.0-SNAPSHOT</version>
</dependency>
```

## Quick start

```java
import net.i2pm.alps.api.*;
import java.nio.file.Path;

// Load a model
PassDocument doc = PassDocument.load(Path.of("OrderProcess.owl"));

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

// Create a model from scratch and save it
PassDocument created = PassDocument.create("http://example.org/models/order");
PassProcessModel model = created.createProcessModel("OrderProcess");
ModelLayer base = model.createLayer("BaseLayer");
Subject clerk = base.createSubject("Clerk");
clerk.setLabel("Clerk", "en");
clerk.setLabel("Sachbearbeiter", "de");
created.save(Path.of("order.owl"));
```

Elements are found by kind or by their `hasModelComponentID`:

```java
List<MessageExchange> exchanges = doc.elements(MessageExchange.class);
Optional<Subject> shop = doc.elementById("Shop").flatMap(e -> e.as(Subject.class));
```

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
| `net.i2pm.alps.core` | The implementation. A `GraphDocument` keeps the model as a Jena graph; element objects are thin views on it. |
| `net.i2pm.alps.vocab` | Constants for every class and property of the bundled ontologies (`StandardPass`, `Alps`), generated from the ontology files. |
| `net.i2pm.alps.snapshot` | Planned: immutable plain-Java copies of a model for fast runtime use, e.g. in a workflow engine. |

Principles:

- **The graph is the single source of truth.** Changes through any element view are immediately visible
  through all others, and saving writes exactly the document's statements.
- **Reading uses inference, writing does not.** Reads go through RDFS inference over the bundled ontologies, so
  `subject.isFullySpecified()` or `element.hasType(...)` respect the class hierarchy. Inferred statements are
  never saved.
- **The API hides the storage.** Because applications only see the interfaces, the graph could later live
  somewhere else (for example in a remote triple store) without changing application code.

### Extending

The view class for an element is chosen by its most specific registered ontology class. Extensions can register
their own classes and views with `TypeRegistry` (see `net.i2pm.alps.core`), and can reach the underlying Jena
model through `GraphDocument.model()` and `GraphDocument.rawModel()`.

### Updating the ontologies

The ontology files live in `src/main/resources/net/i2pm/alps/ontology/`. After replacing one, update the file
names in `Ontologies` and `VocabGenerator` and regenerate the vocabulary classes with
`net.i2pm.alps.tools.VocabGenerator` (in the test sources).

## Related projects

- [Standard PASS ontology](https://github.com/I2PM/Standard-PASS-Ontology)
- [ALPS_ONT](https://github.com/MatthesElstermann/ALPS_ONT), the Abstract Layered PASS ontology
- [alps.net.api](https://github.com/I2PM/alps.net.api), the .NET library this project started from

## License

MIT, see [LICENSE](LICENSE).
