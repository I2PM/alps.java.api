# alps-verification

Checks whether a PASS model keeps the rules of the abstract model (the specification) it implements. Builds on
[alps-java-api](../README.md).

**Status: 0.1.0-SNAPSHOT, first version.** Not supported yet, and reported as "not checked": a few
rare combinations, such as an abstract behavior that is split up over several subjects or a guard that extends another extension.

## What it checks

- **Matching:** what implements what is taken only from `abstract-pass-ont:implements`, never guessed from names.
  Messages may also be a sub-class (`rdfs:subClassOf`) of a matching one.
- **Subjects:** types, required and forbidden messages, merging, partial implementation,
  subject groups and system interfaces, abstract subjects that several subjects share.
- **Behavior:** standard, trigger, precedence, final and advice transitions, flow restrictors, groups, bounds,
  loops, macros, guards.

Every finding names its rule (such as `B5`), the elements in both models and, for behavior, an example run. The result
is `valid`, `not valid` or `not fully checked`; it is never `valid` if something was skipped.

## Use

```java
PassProcessModel spec = ModelVerifier.choose(PassDocument.open("specification.owl"), null);
PassProcessModel impl = ModelVerifier.choose(PassDocument.open("implementation.owl"), null);
VerificationReport report = ModelVerifier.verify(spec, impl, Mode.OPEN_WORLD);
System.out.println(report);       // or report.toJson(), report.result(), report.findings()
```

```sh
java -jar alps-verification-0.1.0-SNAPSHOT-cli.jar specification.owl [more specifications] implementation.owl [--strict] [--json]
```

If a file holds several models, name the one to use with `--spec-model` or `--impl-model` (IRI, ID or label). All extension
layers apply together; `--without-layer` leaves one out.

If the specification implements another one, give both: the rules of each stay in force, and every pair gets its own report
(`ModelVerifier.verifyAll`). `--spec-model` can then be given several times. The worst result decides the exit code. Exit
codes: 0 valid, 1 not valid, 3 not fully checked, 2 wrong use or unreadable file.

| Mode | Links to something that is in neither model |
|---|---|
| open world (default) | a warning, or "not checked" where a rule depends on it |
| `--strict` | an error |

## Tests

`PaperChartTest` runs the chart of the paper "Revisiting the ALPS" (16 rules, 6 behaviors). The other tests hold the
examples of the design document and random behaviors that must be valid implementations of themselves.
`CustomerKingTest` is the example "The customer is king". `AcmeTravelTest` is the travel agency of the DecSerFlow
paper by van der Aalst and Pesic, with 15 ways to break its rules.

The same cases are files in [alps.conformance](https://github.com/I2PM/alps.conformance), folder `verification`, for the
libraries in other languages. `SharedCasesTest` checks them if the suite lies next to this repository (or where the
environment variable `ALPS_CONFORMANCE` says). After changing a test, write them anew:

```sh
rm -r ../../alps.conformance/verification/cases
../mvnw test -Dalps.conformance.export=../../alps.conformance/verification/cases
```
