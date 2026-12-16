package net.i2pm.alps.snapshot;

import net.i2pm.alps.api.PassElement;

import java.util.List;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * What every element of a {@link ProcessSnapshot} has: its IRI, ID, labels, comment, types and literal values.
 * Elements are equal when their IRIs are.
 */
public abstract sealed class ElementSnapshot
        permits SubjectSnapshot, SubjectBehaviorSnapshot, StateSnapshot, TransitionSnapshot, MessageSpecificationSnapshot,
                MessageExchangeSnapshot {

    private final String iri;
    private final String id;
    private final Map<String, String> labels;
    private final String comment;
    private final Set<String> typeIris;
    private final Map<String, List<String>> literals;

    ElementSnapshot(PassElement source) {
        this.iri = source.iri();
        this.id = source.id().orElse(null);
        this.labels = Collections.unmodifiableMap(new LinkedHashMap<>(source.labels())); // keeps the order by tag
        this.comment = source.comment().orElse(null);
        this.typeIris = Set.copyOf(source.typeIris());
        this.literals = Map.copyOf(source.literals());
    }

    /** The element's IRI, its identity in the model. */
    public String iri() {
        return iri;
    }

    /** The model component ID ({@code hasModelComponentID}). */
    public Optional<String> id() {
        return Optional.ofNullable(id);
    }

    /** The label to show: the same rule as {@code PassElement.label()} (English, else untagged, else the first tag). */
    public Optional<String> label() {
        for (var e : labels.entrySet()) {
            if (e.getKey().equals("en") || e.getKey().startsWith("en-")) return Optional.of(e.getValue());
        }
        if (labels.containsKey("")) return Optional.of(labels.get(""));
        return labels.values().stream().findFirst();
    }

    /** All labels by language tag ({@code ""} for none), sorted by tag. */
    public Map<String, String> labels() {
        return labels;
    }

    /** The comment ({@code hasModelComponentComment}). */
    public Optional<String> comment() {
        return Optional.ofNullable(comment);
    }

    /** The types stated in the model (not inferred ones). */
    public Set<String> typeIris() {
        return typeIris;
    }

    /** All literal values stated for the element, by property IRI, such as SimpleSim values. */
    public Map<String, List<String>> literals() {
        return literals;
    }

    /** The first literal value of a property. */
    public Optional<String> value(String propertyIri) {
        List<String> values = literals.get(propertyIri);
        return values == null || values.isEmpty() ? Optional.empty() : Optional.of(values.get(0));
    }

    /** The ID if there is one, else the last part of the IRI: a short name for messages and logs. */
    public String name() {
        if (id != null) return id;
        int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return cut >= 0 && cut < iri.length() - 1 ? iri.substring(cut + 1) : iri;
    }

    @Override
    public final boolean equals(Object o) {
        return o instanceof ElementSnapshot other && other.getClass() == getClass() && other.iri.equals(iri);
    }

    @Override
    public final int hashCode() {
        return iri.hashCode();
    }

    @Override
    public String toString() {
        return getClass().getSimpleName().replace("Snapshot", "") + " " + name();
    }
}
