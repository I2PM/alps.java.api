package net.i2pm.alps.sisi;

import java.time.Duration;

/**
 * A simulated time: mean, standard deviation, minimum and maximum, and whether SiSi could determine it fully
 * ({@code known} is false while a part, such as the waiting time for an answer, is still unknown).
 *
 * @param mean              the expected time
 * @param standardDeviation its spread
 * @param min               the shortest time (with absolute min/max: the shortest path)
 * @param max               the longest time
 * @param known             whether all parts of the time are known
 */
public record TimeStats(Duration mean, Duration standardDeviation, Duration min, Duration max, boolean known) {

    /** No time, known. */
    public static final TimeStats ZERO = new TimeStats(Duration.ZERO, Duration.ZERO, Duration.ZERO, Duration.ZERO, true);

    private static final double NANOS_PER_DAY = 24d * 60 * 60 * 1_000_000_000;

    static Duration toDuration(double days) {
        return Duration.ofNanos(Math.round(days * NANOS_PER_DAY));
    }

    /** The mean in hours, as a number (convenient for reports and comparisons). */
    public double meanHours() {
        return mean.toNanos() / 3_600_000_000_000d;
    }

    @Override
    public String toString() {
        return "mean " + format(mean) + ", sd " + format(standardDeviation) + ", min " + format(min) + ", max "
                + format(max) + (known ? "" : " (not fully known)");
    }

    /** Like SiSi's hour format: hours and minutes, e.g. {@code 26:05 h}. */
    static String format(Duration d) {
        long minutes = Math.round(d.toNanos() / 60_000_000_000d);
        return String.format("%d:%02d h", minutes / 60, minutes % 60);
    }
}
