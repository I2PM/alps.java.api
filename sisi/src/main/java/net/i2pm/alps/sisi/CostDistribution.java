package net.i2pm.alps.sisi;

/** Costs per execution as SiSi describes them (port of {@code SiSi_CostDistribution}). */
final class CostDistribution {

    double mean;
    double standardDeviation;
    double max;
    double min;
    boolean known;

    private double alternativesBaseVariance;
    private double alternativesWeightedMean;
    private double alternativesWeightedSecondMoment;

    static CostDistribution of(double costPerExecution) {
        CostDistribution c = new CostDistribution();
        c.mean = costPerExecution;
        c.min = costPerExecution;
        c.max = costPerExecution;
        c.known = true;
        return c;
    }

    void add(CostDistribution other) {
        mean += other.mean;
        standardDeviation = Math.sqrt(standardDeviation * standardDeviation
                + other.standardDeviation * other.standardDeviation);
        max += other.max;
        min += other.min;
        if (known) known = other.known;
    }

    void beginAlternatives() {
        alternativesBaseVariance = standardDeviation * standardDeviation;
        alternativesWeightedMean = 0;
        alternativesWeightedSecondMoment = 0;
    }

    void addAlternative(CostDistribution other, double chance) {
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

    CostStats toStats() {
        return new CostStats(mean, standardDeviation, min, max);
    }
}
