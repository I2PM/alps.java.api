package net.i2pm.alps.verification;

import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.vocab.Alps;
import net.i2pm.alps.vocab.StandardPass;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Which message counts as which (rules N1 and N2): the same one, one that implements it, or a sub-class of such a
 * message. Sub-classes are stated on the message itself or on its payload definition.
 */
final class Messages {

    enum Match { YES, NO, UNKNOWN }

    private static final String SUB_CLASS_OF = "http://www.w3.org/2000/01/rdf-schema#subClassOf";

    private final Context context;
    /** Payload IRI to the IRI of the message it describes. */
    private final Map<String, String> payloadOwner = new HashMap<>();

    Messages(Context context) {
        this.context = context;
        for (PassProcessModel model : models()) {
            // also the stubs of messages of other models
            for (MessageSpecification m : model.document().elements(MessageSpecification.class)) {
                m.payloads().forEach(p -> payloadOwner.putIfAbsent(p.iri(), m.iri()));
            }
        }
    }

    /** All models that can say what a message is derived from. */
    private List<PassProcessModel> models() {
        List<PassProcessModel> result = new java.util.ArrayList<>(List.of(context.x, context.y));
        result.addAll(context.others);
        return result;
    }

    /** Whether a message of Y counts as a message of X. A null message of X allows every message. */
    Match match(PassElement inY, PassElement inX) {
        if (inX == null) return Match.YES;
        if (inY == null) return Match.NO;
        Set<String> wanted = withPayloads(inX);
        boolean unknown = false;
        Set<String> seen = new HashSet<>();
        Deque<String> todo = new ArrayDeque<>(withPayloads(inY));
        while (!todo.isEmpty()) {
            String iri = todo.poll();
            if (!seen.add(iri)) continue;
            if (wanted.contains(iri)) return Match.YES;
            todo.addAll(parents(iri));
            // A link to a specification that is not available says nothing about this one, but M5 reports it.
            implemented(iri).stream().filter(this::isDescribed).forEach(todo::add);
            if (!isDescribed(iri)) unknown = true;
        }
        return unknown ? Match.UNKNOWN : Match.NO;
    }

    /** Rule N2: at most one parent message. */
    void checkParents() {
        for (PassProcessModel model : List.of(context.x, context.y)) {
            boolean spec = model.equals(context.x);
            for (MessageSpecification m : model.messageSpecifications()) {
                Set<String> parents = new LinkedHashSet<>();
                // The relation between the messages leads; a payload that belongs to no known message adds nothing to it.
                boolean stated = !parents(m.iri()).isEmpty();
                withPayloads(m).forEach(iri -> parents(iri).stream()
                        .filter(p -> !stated || iri.equals(m.iri()) || payloadOwner.containsKey(p))
                        .forEach(p -> parents.add(payloadOwner.getOrDefault(p, p))));
                parents.remove(m.iri());
                // A parent that another parent already has is only a repetition.
                Set<String> indirect = new HashSet<>();
                for (String p : parents) indirect.addAll(ancestors(p));
                parents.removeIf(p -> indirect.contains(p) && !ancestors(p).contains(p));
                if (parents.size() > 1) {
                    context.add("N2", spec ? Severity.SPECIFICATION_ERROR : Severity.ERROR, spec ? m : null, spec ? null : m,
                            "Message " + Names.quoted(m) + " has several parent messages: "
                                    + String.join(", ", parents.stream().map(Names::local).toList()) + ".");
                }
            }
        }
    }

    private Set<String> implemented(String iri) {
        Set<String> result = new LinkedHashSet<>();
        for (PassProcessModel model : models()) {
            model.document().element(iri).ifPresent(e -> result.addAll(Context.implemented(e)));
        }
        return result;
    }

    private Set<String> ancestors(String message) {
        Set<String> result = new HashSet<>();
        Deque<String> todo = new ArrayDeque<>(List.of(message));
        while (!todo.isEmpty()) {
            String iri = todo.poll();
            Set<String> own = new LinkedHashSet<>(List.of(iri));
            payloadOwner.forEach((payload, owner) -> {
                if (owner.equals(iri)) own.add(payload);
            });
            for (String o : own) {
                for (String p : parents(o)) {
                    String parent = payloadOwner.getOrDefault(p, p);
                    if (result.add(parent)) todo.add(parent);
                }
            }
        }
        return result;
    }

    private static Set<String> withPayloads(PassElement message) {
        Set<String> result = new LinkedHashSet<>(List.of(message.iri()));
        message.related(StandardPass.containsPayloadDescription).forEach(p -> result.add(p.iri()));
        return result;
    }

    /** The direct parent classes in either model, without the classes of the ontologies and class expressions. */
    private Set<String> parents(String iri) {
        Set<String> result = new LinkedHashSet<>();
        for (PassProcessModel model : models()) {
            model.document().element(iri).ifPresent(e -> e.related(SUB_CLASS_OF).stream().map(PassElement::iri)
                    .filter(p -> !p.equals(iri) && !p.startsWith("_:") && !p.startsWith(StandardPass.NS)
                            && !p.startsWith(Alps.NS) && !p.startsWith("http://www.w3.org/"))
                    .forEach(result::add));
        }
        return result;
    }

    /**
     * Whether one of the models describes a message, so that all its parents are known. An element of another namespace
     * that no model contains is only a stub, the way Visio writes messages of other models.
     */
    private boolean isDescribed(String iri) {
        for (PassProcessModel model : models()) {
            if (model.document().element(iri).isPresent() && (Names.namespace(iri).equals(Names.namespace(model.iri()))
                    || model.messageSpecifications().stream().anyMatch(m -> withPayloads(m).contains(iri)))) return true;
        }
        return false;
    }
}
