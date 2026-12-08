package net.i2pm.alps.sisi;

/**
 * A duration as SiSi describes it: mean, standard deviation, minimum and maximum, in fractions of a day (as in
 * the Visio add-in, where 1.0 = 24 hours), and whether it is fully known yet. Port of {@code SiSi_Distribution}.
 * Mutable: the simulation builds results by adding to it.
 */
final class Distribution {

    double mean;
    double standardDeviation;
    double max;
    double min;
    boolean known;

    // for combining alternatives (mixture), see beginAlternatives / addAlternative
    private double alternativesBaseVariance;
    private double alternativesWeightedMean;
    private double alternativesWeightedSecondMoment;

    Distribution() { }

    static Distribution known() {
        Distribution d = new Distribution();
        d.known = true;
        return d;
    }

    static Distribution exactly(double days) {
        Distribution d = known();
        d.mean = days;
        d.min = days;
        d.max = days;
        return d;
    }

    /** Sequence: this, then {@code other}. */
    void add(Distribution other) {
        mean += other.mean;
        standardDeviation = Math.sqrt(standardDeviation * standardDeviation
                + other.standardDeviation * other.standardDeviation);
        max += other.max;
        min += other.min;
        if (known) known = other.known;
    }

    /** Adds {@code weight} times {@code other} (e.g. the usable share of a waiting time). */
    void addWeighted(Distribution other, double weight) {
        mean += other.mean * weight;
        standardDeviation = Math.sqrt(standardDeviation * standardDeviation
                + other.standardDeviation * weight * other.standardDeviation * weight);
        max += other.max * weight;
        min += other.min * weight;
        if (known) known = other.known;
    }

    /** Subtracts a duration; no value becomes negative. The deviation stays. */
    Distribution minus(Distribution other) {
        Distribution result = new Distribution();
        result.mean = Math.max(0, mean - other.mean);
        result.min = Math.max(0, min - other.min);
        result.max = Math.max(0, max - other.max);
        return result;
    }

    void subtract(Distribution other) {
        mean = Math.max(0, mean - other.mean);
        min = Math.max(0, min - other.min);
        max = Math.max(0, max - other.max);
    }

    /** Starts combining alternatives (the child paths of a state); the current deviation is kept as base. */
    void beginAlternatives() {
        alternativesBaseVariance = standardDeviation * standardDeviation;
        alternativesWeightedMean = 0;
        alternativesWeightedSecondMoment = 0;
    }

    /**
     * Adds one alternative with its chance (mixture): mean, min and max weighted by the chance, the deviation
     * also contains the spread between the alternatives (variance of a mixture = sum of chance * (sigma^2 +
     * mean^2) - mean of the mixture^2).
     */
    void addAlternative(Distribution other, double chance) {
        mean += other.mean * chance;
        max += other.max * chance;
        min += other.min * chance;
        alternativesWeightedMean += chance * other.mean;
        alternativesWeightedSecondMoment += chance * (other.standardDeviation * other.standardDeviation
                + other.mean * other.mean);
        double mixtureVariance = Math.max(0, alternativesWeightedSecondMoment
                - alternativesWeightedMean * alternativesWeightedMean);
        standardDeviation = Math.sqrt(alternativesBaseVariance + mixtureVariance);
        if (known) known = other.known;
    }

    Distribution copy() {
        Distribution d = new Distribution();
        d.mean = mean;
        d.standardDeviation = standardDeviation;
        d.min = min;
        d.max = max;
        d.known = known;
        return d;
    }

    TimeStats toStats() {
        return new TimeStats(TimeStats.toDuration(mean), TimeStats.toDuration(standardDeviation),
                TimeStats.toDuration(min), TimeStats.toDuration(max), known);
    }

    @Override
    public String toString() {
        return toStats().toString();
    }
}
