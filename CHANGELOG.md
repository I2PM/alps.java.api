# Changelog

## Unreleased

- Lists of elements (`behavior.states()`, `state.outgoingTransitions()`, `subject.behaviors()`, `related(...)`, ...)
  are sorted by IRI, as in the other PASS libraries. They used to follow Jena's internal storage order: stable, but
  different from the other libraries and not chosen by anyone. Where one element is returned and a document states
  several (such as two targets of a transition), it is the first by IRI. Found while writing the getting-started
  tutorial; alps.conformance now checks the order.
- New: [Getting started](docs/GETTING_STARTED.md), a tutorial whose program and output a test keeps up to date.
- New: `doc.elementById(id, Subject.class)` finds an element of a given kind by its ID, without `flatMap(e -> e.as(...))`.
- New: `RdfFormat.CANONICAL_TURTLE`, a Turtle form that every PASS library writes byte for byte the same (one
  statement per line, sorted, fixed prefixes, blank node names from their content), for git diffs and merges; and
  `doc.contentHash()`, the SHA-256 of that form. `doc.save(path, format)` saves to a file in a named format.
- New: the `-all` jar is a command line: `convert` between all formats including the canonical one, and `hash`.
- New: `PassDocument.open(location)` opens a model from where it is stored and `doc.save()` writes it back, but never
  over a change by someone else (`ConcurrentChangeException`); `doc.mergeWithStored()` combines both versions.
  `ModelLocation` stands for the place: files, servers, or own kinds of storage by implementing it.
- New: models on a server. `PassDocument.open("https://...")` works with triple stores that speak the SPARQL 1.1 Graph
  Store Protocol (tested with Apache Jena Fuseki and Oxigraph) and with model files at any web address; `HttpLocation`
  takes `Credentials` for servers with a login.
- New: `PassMerge.threeWay(base, ours, theirs)`, a three-way merge of PASS models with conflicts (`VALUE`, `DELETED`,
  `INVALID`), and the command `merge`, usable as git's merge driver (see the README).
- New layers and behaviors get a priority number, as the PASS tools write it: layers 1, 2, ... in the order they are
  created in a process model (the highest existing number + 1), behaviors 1. Validation no longer reports
  `layer-priority` and `behavior-priority` for models built with the library. New: `setPriority` on behaviors and
  transitions.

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
