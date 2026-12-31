# Changelog

## Unreleased

Added:

- The ALPS ontology has the property `additionalGuardsAllowed` (true or false, default true) for states, behaviors and
  subjects: with false, a specification forbids an implementing model to add guards that can interrupt them. The
  constant is `Alps.additionalGuardsAllowed`.
- The bundled ALPS ontology is version 0.9.1 (so far 0.9.0): `implements` also for messages, POL states and POL
  transitions; deadline timer transitions and time values determined at runtime; `hasInactiveGuardTriggerHandling` for guards of
  individual states. The new terms are constants; there are no typed accessors for them yet.
- Validation rule `ignored-number`: a warning when a priority number, a maximum number of instances or a bound of a multi
  send or receive has a value that is not read as a number (such as `1.0` or `many`), so that it does not get lost
  unnoticed. `*` for an unlimited maximum or upper bound is fine.

Changed:

- The descriptions of the trigger transitions in the ALPS ontology no longer say that the origin must come before the
  target; that is the meaning of the precedence transitions, which are no longer called weaker than a trigger.
- Models with mistakes are read the same way in all PASS libraries (FORMAT.md of alps.conformance, "Faulty elements"):
  - An element with two unrelated types is read as the one that contains the other: process model, layer, subject, behavior,
    state, transition, condition, message exchange, message, in this order.
  - Of several values of a property only literals count, and the smallest text wins.
  - A number is an optional sign and the digits 0-9, within 32 bits.

  So far this library preferred the contents (a process model also typed as a state was not found as a model), took
  whichever value came first, and read `1.0` as 1. `values`, `value` and `literals` are sorted now, too.

Fixed:

- `priority()`, `maximumInstances()` and the multi bounds no longer throw an exception for a number that is too large for an
  `int`; there is no number then.
- A behavior that is listed both in an extension and in the subject it extends (as the Visio add-in writes it, for tools
  that only know standard PASS) belongs to the extension. So far `behavior.subject()` gave whichever subject came first by
  IRI. The extended subject still lists the behavior; validation, `matchingSends`/`matchingReceives` and `setMessage`
  accept both subjects.
- SiSi notes guard behaviors that belong to a subject directly, as in standard PASS without layers, and warns that the
  calculated times are debatable then, as it does for guard extensions.
- SiSi no longer reports a message as never sent or received in the SBD if an extension sorted after its subject, or a
  guard, a macro or a further behavior of the subject itself sends or receives it.

## 1.2.0 (2026-12-27)

Several people can work on one model now: models are opened from files or servers and saved back without overwriting
the changes of others, merged, and kept in git. Released together with the libraries for Python, TypeScript, .NET and
Rust, which give the same results.

New:

- `PassDocument.open(location)` opens a model from where it is stored and `doc.save()` writes it back, but never over a
  change by someone else (`ConcurrentChangeException`); `doc.mergeWithStored()` combines both versions,
  `doc.saveAs(location)` moves the document. `ModelLocation` stands for the place: files, servers, or own kinds of
  storage by implementing it.
- Models on a server: `PassDocument.open("https://...")` works with triple stores that speak the SPARQL 1.1 Graph Store
  Protocol (tested with Apache Jena Fuseki and Oxigraph) and with model files at any web address. `HttpLocation` takes
  `Credentials` for servers with a login.
- `PassMerge.threeWay(base, ours, theirs)`, a three-way merge of PASS models that reports conflicts (`VALUE`, `DELETED`,
  `INVALID`).
- `RdfFormat.CANONICAL_TURTLE`, a Turtle form that every PASS library writes byte for byte the same (one statement per
  line, sorted, fixed prefixes, blank node names from their content), for git; and `doc.contentHash()`, the SHA-256 of
  that form. `doc.save(path, format)` saves to a file in a named format.
- The `-all` jar is a command line: `convert` between all formats, `hash`, and `merge`, which works as git's merge driver.
- `doc.elementById(id, Subject.class)` finds an element of a given kind by its ID.
- `setPriority` on behaviors and transitions.
- Three tutorials: [Getting started](docs/GETTING_STARTED.md), [Working together](docs/WORKING_TOGETHER.md) and
  [Checking and simulating](docs/CHECK_AND_SIMULATE.md). Tests keep their code and output up to date.

Changed:

- Lists of elements (`behavior.states()`, `state.outgoingTransitions()`, `related(...)`, ...) are sorted by IRI, as in
  the other PASS libraries. They used to follow Jena's internal storage order. Where one element is returned and a
  document states several (such as two targets of a transition), it is the first by IRI.
- New layers and behaviors get a priority number, as the PASS tools write it: layers 1, 2, ... in the order they are
  created in a process model (the highest existing number + 1), behaviors 1. Validation no longer reports
  `layer-priority` and `behavior-priority` for models built with the library.
- `RdfFormat` has a new constant; a `switch` over it without `default` needs a case for it.

Security (see [SECURITY.md](SECURITY.md); the same in all PASS libraries):

- JSON-LD that refers to an external context is refused by default, because loading it contacts an address the document
  chooses. `LoadOptions.allowRemoteContexts()` allows it.
- Limits for files made to do harm: how much XML entities may add, how deep a document may be nested, and how many path
  steps SiSi calculates (`SiSiSettings.maxPathSteps`). References to external or undefined XML entities make a document
  unreadable; they used to be left out silently.
- Fix: with Java 24, RDF/XML with more than 2,500 entity references (`&owl;Thing`), as larger exported models have, could
  not be loaded. The library now replaces the entities itself, independent of the Java version.
- Fix: the canonical form and the content hash ran out of stack for blank nodes nested thousands of levels deep.
- Fix: SiSi ran out of stack for subjects that extend each other in a circle.
- Fix: loading took minutes for JSON-LD with tens of thousands of invalid IRIs.
- SiSi's CSV files: texts that a spreadsheet would run as a formula start with an apostrophe.

## 1.1.1 (2026-12-16)

- Fix: `label()` and `labels()` depended on statement order when an element had several labels without an English
  or untagged one, several English ones, or several with the same tag; in snapshots and SiSi the shown label could
  even change from run to run. Labels are now sorted by language tag, the smallest text wins within a tag, and
  `label()` takes the first English tag, else the untagged label, else the first tag: the rule of the other PASS
  libraries. Found by alps.conformance's language-tags.owl.
- Validation findings that tie in severity, rule and element are ordered by their message, so the order no longer
  depends on Jena's hash order (the same in all PASS libraries).
- Fix: a document with an `xsd:duration` literal whose seconds exceed 2,147,483,647 (such as `"PT2147483648S"`), or
  with some long fractions of a second, could not be loaded: Jena's parser threw a `NumberFormatException`. Such
  values are now valid, as the same text is as `xsd:dayTimeDuration`; every other duration is still decided by Jena.
  The rule is written down for all PASS libraries in alps.conformance's FORMAT.md.
- Fix: after a statement was removed, elements could lose inferred types that other statements still imply. For
  example, a receive state that stopped being the initial state (because another state became initial) was no
  longer recognized as a state: it dropped out of `behavior.states()` and was read as a generic element until the
  document was reloaded. Jena's forward rules retract every conclusion of a removed statement; the inferences are
  now recomputed after removals. Found by the new conformance suite, [alps.conformance](https://github.com/I2PM/alps.conformance).
- `PassDocument.revision()` counts every change of the document's statements, also changes made directly in the
  raw model. `validate()` reuses its report while the document is unchanged, and `currentValidation()` gives the
  last report if it is still current, so a later step (such as SiSi's model check) need not validate again.
- Validation logs at DEBUG how long it took and when a report was reused.
- Editing is fast for large models. Each removal used to recompute all inferences (re-linking 400 transitions took
  68 s, deleting 200 states 29 s). The inferences no longer come from Jena's rule engine but are kept up to date
  edit by edit, as in the Python, TypeScript and .NET libraries: an added statement adds what it entails, a removed
  one takes out those of its conclusions that no remaining statement entails. Re-linking 2,000 transitions now takes
  about 0.05 s, deleting 1,000 states 0.8 s. Results are unchanged (the conformance suite and 30 real models give
  identical output). Bulk removals made directly in the raw model (`removeAll`) now also count as changes.

alps-sisi 1.1.1 (was 0.1.0; versioned with the library from now on): the model check of the Visio add-in as
`ModelCheck` (SiSi at depth 2 with the Model Check button's settings, reporting only its findings; optionally the
ontology validation first). Findings carry the add-in's section (construction, additional, runtime chance), and
`findings.csv` starts with it. The model check report gives advice and has a JSON form for programs and agents; SiSi
logs a summary of every run through SLF4J. The CLI has `--check [--depth N] [--validate] [--json]`. Fix: the model
check reported a fresh validation as reused when SiSi did not run.

## 1.1.0 (2026-12-08)

The first release, and a complete rebuild: the library now uses Apache Jena's graph and inference instead of
parsing triples itself. It has a new API (package `net.i2pm.alps`, Maven `net.i2pm.alps:alps-java-api`); nothing
of the earlier, never released `1.0-SNAPSHOT` (`alps.java.api`) is compatible. The version follows Standard
PASS 1.1.0.

- Load and save RDF/XML, JSON-LD, Turtle and N-Triples; RDF/XML and JSON-LD are told apart by content.
- Plain Java interfaces for process models, layers, subjects, behaviors, states, transitions, conditions,
  message exchanges and message specifications, with kinds (enums) for their variants. No Jena types in the API.
- Reading through inference over the bundled Standard PASS 1.1.0 and ALPS 0.9.0 ontologies: class and
  property hierarchies, and every inverse property, so links read from both ends.
- Editing that keeps the model consistent, and cascading delete.
- Saving writes links in both directions by default (`SaveOptions.linksAsStated()` for exact round trips).
- Tolerant loading: invalid IRIs are repaired and reported (or refused in strict mode); literals that do not
  match their datatype are kept and reported.
- Validation (`doc.validate()`): structure (SHACL), contradictions, link types, behavior and interaction checks;
  switchable, and optionally run on load or save.
- Snapshots (`model.snapshot()`): immutable plain-Java copies for fast runtime use.
- `StandardPass` and `Alps`: the IRIs of all ontology terms.
- Release files: the jar, an all-in-one jar with dependencies (`-all`), sources and JavaDoc.

SiSi 0.1.0 (`net.i2pm.alps:alps-sisi`, folder `sisi`): a port of the Visio add-in's SiSi model check and
simulation, verified against Visio SiSi on one model; with a command line jar (`-cli`).
