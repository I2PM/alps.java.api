package net.i2pm.alps.api;

import java.util.List;

/** A PASS process model ({@code PASSProcessModel}). */
public interface PassProcessModel extends InteractionContainer {

    /** All elements of a kind contained in this model, directly or through layers and behaviors, sorted by IRI. */
    <T extends PassElement> List<T> elements(Class<T> kind);

    /** The ALPS layers of this model. */
    List<ModelLayer> layers();

    /** Subjects marked as start subjects (by {@code hasStartSubject} or the {@code StartSubject} type). */
    List<Subject> startSubjects();

    /** Adds a new standard layer to this model. */
    ModelLayer createLayer(String id);

    /** Adds a new layer of the given kind to this model. */
    ModelLayer createLayer(String id, ModelLayer.Kind kind);

    /**
     * An immutable copy of this model in plain Java objects, for fast runtime use such as a workflow engine (see
     * {@link net.i2pm.alps.snapshot.ProcessSnapshot}). Later changes to the document do not affect it.
     */
    default net.i2pm.alps.snapshot.ProcessSnapshot snapshot() {
        return net.i2pm.alps.snapshot.ProcessSnapshot.of(this);
    }
}
