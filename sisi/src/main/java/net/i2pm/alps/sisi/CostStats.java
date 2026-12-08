package net.i2pm.alps.sisi;

/**
 * Simulated costs per execution, in the currency of the model.
 *
 * @param mean              expected costs
 * @param standardDeviation their spread
 * @param min               lowest costs
 * @param max               highest costs
 */
public record CostStats(double mean, double standardDeviation, double min, double max) {

    public static final CostStats ZERO = new CostStats(0, 0, 0, 0);
}
