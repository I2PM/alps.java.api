# alps-sisi

SiSi (SimpleSim) for Java: the model check and time/chance simulation of the ALPS Visio add-in, ported from its
VBA (`SiSi_*` in the add-in's sources) to work on [alps-java-api](../README.md) models instead of Visio drawings.
It reads the SimpleSim values the add-in exports into OWL (durations, choice chances, end stay chances, billed
waiting time, costs, timeouts).

**Status: 1.1.1, released with alps.java.api 1.1.1.** All five steps are done. On Example5 (two communicating
subjects, one missing answer) every result Visio SiSi saved matches (see below). Its results are the reference for
the SiSi ports in alps.python.api, alps.typescript.api, alps.net.api and alps.rust.api (the 22 SiSi models of
[alps.conformance](https://github.com/I2PM/alps.conformance) and 30 real models give identical results). Choice segments and extensions with behaviors
are not yet compared with Visio, because no exported model with them exists yet.

| Step | Content | State |
|---|---|---|
| 1 | Durations and costs (mean, deviation, min, max; uniform from min/max; sequence and mixture of alternatives), reading the SimpleSim values | done |
| 2 | Paths inside one subject: the unrolled path tree with recursion depth, choice chances, end stay chances, duration timeouts (normal tail), receive-state timeouts and user cancels, macros, billed times, costs, end-state chances, and the model check findings made while building the paths | done |
| 3 | Communication: response, first-send and trigger paths, waiting times for messages, transmission times, activation chances and waiting until activation, interface subject response definitions, the repeated calculation across subjects | done |
| 4 | Choice segments (paths one after the other, optional paths, model check of path boundaries), extension behaviors (entered at state references, further entry points checked, answering for the extended subject), guard behaviors (reported, not part of runtimes), macro and stand-alone macro subjects | done |
| 5 | VSM times per state category (main, secondary, waiting) and the VSM summary (message transmission by VSM message type, subjects' VSM times), element category times per subject and for the process, message category transmission times, reports (text, CSV, HTML) instead of the Excel export | done |

Choice segment paths run in IRI order: an export does not keep the order of the paths in Visio's container list.
As all paths run, this changes no times. The end of a path is a transition to the path itself, as drawn in Visio.

Extensions are found through `extends`, whatever the order of the subjects (in Visio SiSi, a base subject only
finds the extensions set up before it).

Subjects and messages are matched by label, as in SiSi. Subjects are set up in IRI order (Visio uses the order
of the shapes on the page); as SiSi recalculates until all times are known, the order should only matter where a
time never becomes known.

A time stays "not fully known" when a waiting time cannot be traced to the sender's paths, for example when a
subject never sends the message, or a sending subject has no path to an end.

Fixed in both versions (December 2026): the waiting time until activation of a subject that starts by receiving
was judged only by the start state's last child path. For a start state that is also an end state, that is the
stay path without a sender, so the time never became known. Now it is known when it is known for every receive
path of the start state (`activationKnownForAllReceivePaths`; in the VBA `SiSi_PathTree.tryTodeterminTreeDuration`).

## Use

```java
SimulationResult result = SiSi.run(doc.processModels().get(0));          // or SiSi.run(model, settings)
SubjectResult clerk = result.subject("Clerk").orElseThrow();
clerk.activeDuration();      // TimeStats: mean, standard deviation, min, max, known
clerk.endStateChances();     // chance per end state
result.findings();           // the model check, with SiSi's messages
System.out.println(result.report());
```

Settings (`SiSiSettings.defaults()`) follow the add-in: recursion depth 3, min/max at 6 sigmas, absolute min/max,
a note when the end-state chances of a subject add up to less than 90%.

## Model check

In Visio, SiSi also runs behind the **Model Check** button: the same simulation with recursion depth 2, showing only
the findings. `ModelCheck` does the same:

```java
ModelCheckReport check = ModelCheck.run(model);                  // depth 2, the button's settings
check.constructionProblems();                                    // fix these first
check.findings(Finding.Section.ADDITIONAL);                      // one section; check.findings() for all
System.out.println(check);                                       // by section, with advice what to do next
String json = check.toJson();                                    // the same for programs and agents

ModelCheckOptions options = ModelCheckOptions.defaults()
        .withDepth(1)                                            // 1 to 5; 1 is fast and enough for construction problems
        .withValidation();                                       // the ontology validation first
ModelCheck.run(model, options);
```

The findings are sorted into the add-in's sections: **construction problems** (found while setting up the subjects
and their paths: the structure is broken), **additional problems** (found while working out the communication) and
**runtime chance problems** (chances of paths and end states). Fix construction problems first: the other findings
are often consequences of them. `advice()` says what to do next, in the words the add-in's agent API uses.

Three checks build on each other: the ontology validation alone (`doc.validate()`), SiSi's model check alone, or
both. SiSi's results are only meaningful for a model without validation errors, so with `withValidation()` SiSi does
not run if the validation finds errors (unless `simulatingDespiteValidationErrors()`). A validation made after the
document's last change is reused instead of validating again (`doc.currentValidation()`, `doc.revision()`).

SiSi logs through SLF4J (logger `net.i2pm.alps.sisi.SiSi`): a summary of every run at INFO (subjects, findings per
section, time), and at DEBUG each subject's path tree, each finding and the number of iterations.

## Pilot application

```
java -jar alps-sisi-1.1.1-cli.jar model.owl [--depth N] [--weighted-min-max] [--validate] [--html file] [--csv folder]
java -jar alps-sisi-1.1.1-cli.jar model.owl --check [--depth N] [--validate] [--json]
```

The `-cli` jar contains everything it needs. To build it (Maven is downloaded by the wrapper):

```
./mvnw install                   # in the parent folder: installs alps-java-api 1.1.0
cd sisi && ./mvnw package        # builds target/alps-sisi-1.1.1.jar and target/alps-sisi-1.1.1-cli.jar
```

`--validate` also runs the library's ontology-based validation before SiSi. `--html report.html` writes a
self-contained HTML report (overview, times per subject, end-state chances, element categories, value stream
summary, model check); `--csv folder` writes `subjects.csv`, `end-states.csv` and `findings.csv` (semicolon-separated,
times in hours). In code: `Reports.html(result, title)`, `Reports.subjectsCsv(result)` and so on.

Not ported: the cycle time sum of the VSM summary (a value the add-in keeps on the subject shapes, not exported),
the diagrams of the Excel export.

## Checking against Visio SiSi

To verify the port, the same models need results from Visio SiSi: run SiSi in Visio on a model with SimpleSim
values, export the model to OWL, and keep SiSi's results (the values it writes into the subject shapes, or its
Excel export). Those become reference tests.

`VisioReferenceTest` does this for Example5 from the SimpleSim examples: Visio SiSi saved its results in the subject
shapes of Example5.vsdx (in days), and `src/test/resources/.../Example5.owl` was exported from the same drawing. All
saved values (active, waiting and activation times with mean, sd, min and max, and the known flags) match the port to
within 0.001 h.

`RealModelsSiSiTest` runs SiSi on every model in a folder (`./mvnw test -Dalps.realModels=<folder>`, the same switch as
the library's smoke test) and checks that it does not fail, gives the same result twice and gives sane numbers. On
2026-12-08 it passed for 30 models (the Visio add-in's test models, the reference processes, Text-to-PASS output).
