package net.i2pm.alps.api;

import java.util.List;
import java.util.OptionalInt;

/** An ALPS model layer ({@code abstract-pass-ont:ModelLayer}). */
public interface ModelLayer extends PassElement {

    /** Elements this layer contains directly. */
    List<PassElement> contents();

    /** Subjects in this layer. */
    List<Subject> subjects();

    /** The layer's {@code hasPriorityNumber}. */
    OptionalInt priority();

    /** Layers this layer extends ({@code abstract-pass-ont:extends}). */
    List<ModelLayer> extendedLayers();

    /** Adds a new fully specified subject to this layer. */
    Subject createSubject(String id);
}
