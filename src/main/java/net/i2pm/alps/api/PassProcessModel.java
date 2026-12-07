package net.i2pm.alps.api;

import java.util.List;

/** A PASS process model ({@code PASSProcessModel}). */
public interface PassProcessModel extends PassElement {

    /** Elements this model contains directly ({@code contains}). */
    List<PassElement> contents();

    /** All elements of a kind contained in this model, directly or through layers and behaviors. */
    <T extends PassElement> List<T> allElements(Class<T> kind);

    /** The ALPS layers of this model. */
    List<ModelLayer> layers();

    /** All subjects of this model, across layers. */
    List<Subject> subjects();

    /** Subjects marked as start subjects (by {@code hasStartSubject} or the {@code StartSubject} type). */
    List<Subject> startSubjects();

    /** Adds a new layer to this model. */
    ModelLayer createLayer(String id);

    /** Adds a new fully specified subject directly to this model. */
    Subject createSubject(String id);
}
