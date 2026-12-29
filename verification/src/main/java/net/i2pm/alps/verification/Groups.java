package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.vocab.Alps;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Who stands for whom, including subject groups and system interfaces (rule S9). A message of a group counts for every
 * subject in it.
 */
final class Groups {

    /** IRI of a subject of X to the subjects of Y that have a link to it. */
    private final Map<String, List<Subject>> implementers;
    /** IRI of a subject of Y to the subjects of X it has a link to. */
    private final Map<String, List<Subject>> implemented;
    /** IRIs of the subjects of X that several subjects of Y share, so that each does only a part (rule S10). */
    private final Set<String> split;
    private final Map<String, Set<Subject>> xGroups;
    private final Map<String, Set<Subject>> yGroups;

    Groups(Collection<Subject> xSubjects, Collection<Subject> ySubjects, Map<String, List<Subject>> implementers,
           Map<String, List<Subject>> implemented, Set<String> split) {
        this.split = split;
        this.implementers = implementers;
        this.implemented = implemented;
        this.xGroups = groupsOf(xSubjects);
        this.yGroups = groupsOf(ySubjects);
    }

    static boolean isGroup(PassElement s) {
        return s instanceof Subject && (s.hasType(Alps.SubjectGroup) || s.hasType(Alps.SystemInterfaceSubject));
    }

    /** Everything inside a group, also in groups inside it. */
    static Set<Subject> content(PassElement group) {
        Set<Subject> result = new LinkedHashSet<>();
        if (!isGroup(group)) return result;
        List<Subject> todo = new ArrayList<>(((Subject) group).members());
        while (!todo.isEmpty()) {
            Subject s = todo.removeFirst();
            if (!s.equals(group) && result.add(s) && isGroup(s)) todo.addAll(s.members());
        }
        return result;
    }

    /** IRI of a subject to the groups it is in. */
    private static Map<String, Set<Subject>> groupsOf(Collection<Subject> subjects) {
        Map<String, Set<Subject>> result = new LinkedHashMap<>();
        for (Subject g : subjects) {
            for (Subject s : content(g)) result.computeIfAbsent(s.iri(), k -> new LinkedHashSet<>()).add(g);
        }
        return result;
    }

    /** The exchanges with one for every subject that is or is in the sender or receiver. */
    static List<Exchange> expand(List<Exchange> exchanges) {
        List<Exchange> result = new ArrayList<>();
        for (Exchange e : exchanges) {
            for (PassElement from : withContent(e.sender())) {
                for (PassElement to : withContent(e.receiver())) {
                    if (!from.equals(to) || e.sender().equals(e.receiver())) {
                        result.add(new Exchange(e.element(), e.type(), from, to, e.message()));
                    }
                }
            }
        }
        return result;
    }

    private static Set<PassElement> withContent(PassElement s) {
        Set<PassElement> result = new LinkedHashSet<>(List.of(s));
        result.addAll(content(s));
        return result;
    }

    /**
     * The subjects of Y that have to do what a subject of X does. In each of the sets one subject is enough: every
     * implementer of a normal subject is a set of its own. All that stand for a group or share a subject are one set.
     */
    List<Set<Subject>> units(PassElement x) {
        List<Set<Subject>> result = new ArrayList<>();
        for (Subject y : implementers.getOrDefault(x.iri(), List.of())) {
            Set<Subject> unit = new LinkedHashSet<>(List.of(y));
            unit.addAll(content(y));
            result.add(unit);
        }
        if (!isGroup(x) && !split.contains(x.iri())) return result;
        Set<Subject> all = new LinkedHashSet<>();
        result.forEach(all::addAll);
        for (Subject s : content(x)) {
            if (!isGroup(s)) units(s).forEach(all::addAll);
            else implementers.getOrDefault(s.iri(), List.of()).forEach(y -> {
                all.add(y);
                all.addAll(content(y));
            });
        }
        return all.isEmpty() ? List.of() : List.of(all);
    }

    /** All subjects of Y that stand for a subject or group of X. */
    Set<Subject> implementers(PassElement x) {
        Set<Subject> result = new LinkedHashSet<>();
        units(x).forEach(result::addAll);
        return result;
    }

    /** For every subject of X the subjects and groups of Y that may be the partner of a message in its place. */
    Map<String, List<Subject>> partners(Collection<Subject> xSubjects) {
        Map<String, List<Subject>> result = new LinkedHashMap<>();
        for (Subject x : xSubjects) {
            Set<Subject> all = implementers(x);
            for (Subject y : List.copyOf(all)) all.addAll(yGroups.getOrDefault(y.iri(), Set.of()));
            result.put(x.iri(), List.copyOf(all));
        }
        return result;
    }

    /** What a subject of Y stands for in X: by its links, by those of the groups it is in, and the groups around that. */
    List<Subject> covered(PassElement y) {
        Set<Subject> result = new LinkedHashSet<>(implemented.getOrDefault(y.iri(), List.of()));
        yGroups.getOrDefault(y.iri(), Set.of()).forEach(g -> result.addAll(implemented.getOrDefault(g.iri(), List.of())));
        for (Subject x : List.copyOf(result)) result.addAll(xGroups.getOrDefault(x.iri(), Set.of()));
        return List.copyOf(result);
    }
}
