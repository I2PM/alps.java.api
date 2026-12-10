package net.i2pm.alps.sisi;

/**
 * Settings of a SiSi run, with the defaults of the Visio add-in.
 *
 * @param maxRecursionDepth         how often one state may occur on one path before the path is cut off (loops)
 * @param sigmasForMinMax           without min or max, they are mean -/+ this many standard deviations
 * @param useAbsoluteMinMax         min and max of a state are those of its shortest and longest path, instead of
 *                                  chance-weighted averages (the model check and the add-in's agent use this)
 * @param warningLevelForPathChances report a subject whose chances to reach an end state add up to less
 */
public record SiSiSettings(int maxRecursionDepth, int sigmasForMinMax, boolean useAbsoluteMinMax,
                           double warningLevelForPathChances) {

    /** The add-in's defaults: depth 3, 6 sigmas, absolute min/max, warning below 90%. */
    public static SiSiSettings defaults() {
        return new SiSiSettings(3, 6, true, 0.9);
    }

    /**
     * The settings of the Visio add-in's Model Check button: depth 2, 1 sigma, absolute min/max, warning below 90%.
     * Its times are not meant to be read, only its findings (see {@link ModelCheck}).
     */
    public static SiSiSettings modelCheck() {
        return new SiSiSettings(2, 1, true, 0.9);
    }

    public SiSiSettings withMaxRecursionDepth(int depth) {
        return new SiSiSettings(depth, sigmasForMinMax, useAbsoluteMinMax, warningLevelForPathChances);
    }

    public SiSiSettings withAbsoluteMinMax(boolean absolute) {
        return new SiSiSettings(maxRecursionDepth, sigmasForMinMax, absolute, warningLevelForPathChances);
    }
}
