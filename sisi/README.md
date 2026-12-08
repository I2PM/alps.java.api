# alps-sisi

SiSi (SimpleSim) for Java: the model check and time/chance simulation of the ALPS Visio add-in, ported from its
VBA (`SiSi_*` in the add-in's sources) to work on [alps-java-api](../README.md) models instead of Visio drawings.
It reads the SimpleSim values the add-in exports into OWL (durations, choice chances, end stay chances, billed
waiting time, costs, timeouts).

**Status: being ported.** Steps 1 and 2 of 5 are done. Results are not yet compared with Visio SiSi's output.

| Step | Content | State |
|---|---|---|
| 1 | Durations and costs (mean, deviation, min, max; uniform from min/max; sequence and mixture of alternatives), reading the SimpleSim values | done |
| 2 | Paths inside one subject: the unrolled path tree with recursion depth, choice chances, end stay chances, duration timeouts (normal tail), receive-state timeouts and user cancels, macros, billed times, costs, end-state chances, and the model check findings made while building the paths | done |
| 3 | Communication: response, first-send and trigger paths, waiting times for messages, transmission times, activation chances, the repeated calculation across subjects | next |
| 4 | Choice segments, extension and guard behaviors, interface subject response definitions | |
| 5 | Value stream (VSM) summary, element categories, reports (CSV/HTML) | |

Until step 3, the waiting time after a receive transition is unknown (0, marked "not fully known"), and the
receive transitions of a state share its chance equally.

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

## Pilot application

```
mvn install                      # in the parent folder: installs alps-java-api
mvn -f sisi/pom.xml package
java -cp <classpath> net.i2pm.alps.sisi.Main model.owl [--depth N] [--weighted-min-max] [--validate]
```

`--validate` also runs the library's ontology-based validation before SiSi.

## Checking against Visio SiSi

To verify the port, the same models need results from Visio SiSi: run SiSi in Visio on a model with SimpleSim
values, export the model to OWL, and keep SiSi's results (the values it writes into the subject shapes, or its
Excel export). Those become reference tests.
