package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Checks whether a PASS model keeps the rules of the abstract model (specification) it implements. The rules, with
 * examples, are in the design document; every {@link Finding} names its rule.
 * <p>
 * What implements what is taken only from {@code abstract-pass-ont:implements}, messages from {@code rdfs:subClassOf}.
 * The models may come from several documents or from the same one. None is changed.
 */
public final class ModelVerifier {

    private ModelVerifier() { }

    /** Checks in {@link Mode#OPEN_WORLD}. */
    public static VerificationReport verify(PassProcessModel specification, PassProcessModel implementation) {
        return verify(specification, implementation, Mode.OPEN_WORLD);
    }

    public static VerificationReport verify(PassProcessModel specification, PassProcessModel implementation, Mode mode) {
        return verify(specification, implementation, mode, List.of());
    }

    /**
     * Checks the models without some of their layers. Normally all extension layers of a model apply together; this is for
     * variants that are never used at the same time.
     *
     * @param without the IRI, ID or label of each layer to leave out, in either model
     * @throws IllegalArgumentException if neither model has such a layer
     */
    public static VerificationReport verify(PassProcessModel specification, PassProcessModel implementation, Mode mode,
                                            Collection<String> without) {
        return verifyAll(List.of(specification), implementation, mode, without).getFirst();
    }

    /**
     * Checks a model against several specifications, which may implement each other (rule C1). Links count through the
     * models between: if I implements C, and C implements B, then I is checked against B as well.
     *
     * @return the reports of the implementing model, one per specification in the given order, and then those of every
     *         specification that implements another one of them
     */
    public static List<VerificationReport> verifyAll(List<PassProcessModel> specifications, PassProcessModel implementation, Mode mode,
                                                     Collection<String> without) {
        List<PassProcessModel> given = new ArrayList<>(specifications);
        given.add(implementation);
        for (int i = 0; i < given.size(); i++) {
            if (given.indexOf(given.get(i)) != i) {
                throw new IllegalArgumentException("The same model is given twice: " + given.get(i).iri());
            }
        }
        if (specifications.isEmpty()) throw new IllegalArgumentException("No specification is given");
        for (String name : without) {
            if (given.stream().flatMap(m -> m.layers().stream()).noneMatch(l -> name.equals(l.iri())
                    || name.equals(l.id().orElse(null)) || l.labels().containsValue(name))) {
                throw new IllegalArgumentException("No such layer: " + name);
            }
        }
        Map<PassDocument, List<PassProcessModel>> documents = new IdentityHashMap<>();
        given.forEach(m -> documents.computeIfAbsent(m.document(), d -> new ArrayList<>()).add(m));
        Map<PassDocument, Extensions.Result> combined = new IdentityHashMap<>();
        documents.forEach((d, models) -> combined.put(d, Extensions.combine(d, models, without, Map.of())));
        // Links may lead to elements that extensions of a model in another document have replaced.
        Map<PassDocument, Extensions.Result> renamed = new IdentityHashMap<>(combined);
        documents.forEach((d, models) -> {
            Map<String, String> names = new HashMap<>();
            combined.forEach((other, result) -> {
                if (other != d) names.putAll(result.names());
            });
            if (!names.isEmpty()) renamed.put(d, Extensions.combine(d, models, without, names));
        });
        Map<PassDocument, PassDocument> ready = new IdentityHashMap<>();
        renamed.forEach((d, result) -> ready.put(d, Extensions.withOpenTargets(result.document(), documents.get(d), specifications)));
        List<PassProcessModel> all = current(given, ready);
        if (specifications.size() > 1) {
            Map<String, Set<String>> links = linksThroughOthers(all);
            if (!links.isEmpty()) {
                ready.replaceAll((d, copy) -> {
                    Map<String, Set<String>> own = new HashMap<>(links);
                    own.keySet().removeIf(iri -> copy.element(iri).isEmpty());
                    return own.isEmpty() ? copy : Extensions.withLinks(copy, own);
                });
                all = current(given, ready);
            }
        }
        List<List<Extensions.Remark>> remarks = given.stream().map(m -> {
            Set<String> own = new HashSet<>();
            m.elements(PassElement.class).forEach(e -> own.add(e.iri()));
            return renamed.get(m.document()).remarks().stream().filter(r -> own.contains(r.element().iri())).toList();
        }).toList();
        List<VerificationReport> result = new ArrayList<>();
        int last = given.size() - 1;
        for (int y = last; y >= 0; y--) {
            for (int x = 0; x < last; x++) {
                if (x == y || y != last && !implementsPartOf(all.get(y), all.get(x))) continue;
                List<PassProcessModel> others = new ArrayList<>(all.subList(0, last));
                others.removeAll(List.of(all.get(x), all.get(y)));
                Context context = new Context(all.get(x), all.get(y), mode, others);
                remarks.get(x).forEach(r -> context.add(r, true));
                remarks.get(y).forEach(r -> context.add(r, false));
                context.checkOwnSpecifications();
                new SubjectCheck(context).run();
                result.add(new VerificationReport(Finding.Element.of(given.get(x)), Finding.Element.of(given.get(y)), mode, context.findings()));
            }
        }
        return List.copyOf(result);
    }

    private static List<PassProcessModel> current(List<PassProcessModel> given, Map<PassDocument, PassDocument> ready) {
        return given.stream().map(m -> Extensions.same(ready.get(m.document()), List.of(m)).getFirst()).toList();
    }

    private static boolean implementsPartOf(PassProcessModel y, PassProcessModel x) {
        Set<String> own = new HashSet<>();
        x.elements(PassElement.class).forEach(e -> own.add(e.iri()));
        return y.elements(PassElement.class).stream().anyMatch(e -> Context.implemented(e).stream().anyMatch(own::contains));
    }

    /** For every element what it implements only through elements of the other models. */
    private static Map<String, Set<String>> linksThroughOthers(List<PassProcessModel> all) {
        Map<String, Set<String>> direct = new LinkedHashMap<>();
        for (PassProcessModel m : all) {
            for (PassElement e : m.elements(PassElement.class)) {
                Set<String> targets = Context.implemented(e);
                if (!targets.isEmpty()) direct.computeIfAbsent(e.iri(), k -> new LinkedHashSet<>()).addAll(targets);
            }
        }
        Map<String, Set<String>> result = new LinkedHashMap<>();
        direct.forEach((iri, targets) -> {
            Set<String> seen = new LinkedHashSet<>();
            Deque<String> todo = new ArrayDeque<>(targets);
            while (!todo.isEmpty()) {
                String next = todo.poll();
                if (seen.add(next)) todo.addAll(direct.getOrDefault(next, Set.of()));
            }
            seen.removeAll(targets);
            seen.remove(iri);
            if (!seen.isEmpty()) result.put(iri, seen);
        });
        return result;
    }

    /**
     * The model of a document with the given IRI, ID or label. {@code name} may be null if the document holds only
     * one model.
     *
     * @throws IllegalArgumentException if there is no such model, or if the choice is not clear
     */
    public static PassProcessModel choose(PassDocument document, String name) {
        List<PassProcessModel> all = document.processModels();
        List<PassProcessModel> found = name == null ? all : all.stream().filter(m -> name.equals(m.iri())
                || name.equals(m.id().orElse(null)) || m.labels().containsValue(name)).toList();
        if (found.size() == 1) return found.getFirst();
        throw new IllegalArgumentException((found.isEmpty() ? "No such process model" : "Several process models, name one")
                + "; the file holds: " + all.stream().map(m -> Names.quoted(m) + " <" + m.iri() + ">").toList());
    }
}
