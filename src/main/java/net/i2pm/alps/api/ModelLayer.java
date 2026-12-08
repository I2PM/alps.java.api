package net.i2pm.alps.api;

import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;

/** An ALPS model layer ({@code abstract-pass-ont:ModelLayer}). */
public interface ModelLayer extends InteractionContainer {

    /** The kind of layer, from its most specific ALPS layer class. */
    enum Kind { STANDARD, BASE, EXTENSION, GUARD, MACRO, ABSTRACT }

    Kind kind();

    /** The process model this layer belongs to. */
    Optional<PassProcessModel> processModel();

    /** The layer's {@code hasPriorityNumber}. */
    OptionalInt priority();

    void setPriority(int priority);

    /** Layers this layer extends ({@code abstract-pass-ont:extends}). */
    List<ModelLayer> extendedLayers();

    /** Layers this guard layer guards ({@code abstract-pass-ont:guardsLayer}). */
    List<ModelLayer> guardedLayers();
}
