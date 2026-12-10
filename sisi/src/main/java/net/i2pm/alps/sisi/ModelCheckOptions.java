package net.i2pm.alps.sisi;

/**
 * What {@link ModelCheck} does: the recursion depth of its SiSi run, and whether the library's ontology validation
 * runs first. Immutable.
 * <pre>{@code
 * ModelCheckOptions.defaults()                              // SiSi only, depth 2 (the Model Check button)
 * ModelCheckOptions.defaults().withDepth(1)                 // faster: enough for construction problems
 * ModelCheckOptions.defaults().withValidation()             // validation first (or its still current result), then SiSi
 * ModelCheckOptions.defaults().withValidation().simulatingDespiteValidationErrors()
 * }</pre>
 */
public final class ModelCheckOptions {

    private final int depth;
    private final boolean validation;
    private final boolean simulateDespiteValidationErrors;

    private ModelCheckOptions(int depth, boolean validation, boolean simulateDespiteValidationErrors) {
        this.depth = depth;
        this.validation = validation;
        this.simulateDespiteValidationErrors = simulateDespiteValidationErrors;
    }

    /** The Visio add-in's Model Check button: SiSi with recursion depth 2, without the ontology validation. */
    public static ModelCheckOptions defaults() {
        return new ModelCheckOptions(2, false, false);
    }

    /**
     * The recursion depth of the SiSi run, 1 to 5: 1 already reaches every element (enough for construction
     * problems), 2 or 3 give reliable runtime chances; time and memory grow exponentially with it.
     */
    public ModelCheckOptions withDepth(int depth) {
        if (depth < 1 || depth > 5) {
            throw new IllegalArgumentException("The model check's depth must be 1 to 5, not " + depth);
        }
        return new ModelCheckOptions(depth, validation, simulateDespiteValidationErrors);
    }

    /**
     * Runs the library's ontology validation before SiSi, with the document's validation options. If the document
     * was validated after its last change, that result is used instead of validating again. With validation
     * errors SiSi does not run, as its results would not be meaningful (see {@link
     * #simulatingDespiteValidationErrors()}).
     */
    public ModelCheckOptions withValidation() {
        return new ModelCheckOptions(depth, true, simulateDespiteValidationErrors);
    }

    /** Runs SiSi even if the validation found errors. */
    public ModelCheckOptions simulatingDespiteValidationErrors() {
        return new ModelCheckOptions(depth, validation, true);
    }

    public int depth() {
        return depth;
    }

    public boolean validates() {
        return validation;
    }

    public boolean simulatesDespiteValidationErrors() {
        return simulateDespiteValidationErrors;
    }

    @Override
    public String toString() {
        return "ModelCheckOptions[depth=" + depth + ", validation=" + validation
                + ", simulateDespiteValidationErrors=" + simulateDespiteValidationErrors + "]";
    }
}
