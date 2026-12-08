package net.i2pm.alps.sisi;

import java.util.ArrayList;
import java.util.List;

/**
 * All paths of a subject that lead to one kind of answer (a response to an inquiry, a first send, or a triggered
 * send), with their combined time and chance. Port of {@code SiSi_ResponseObject}.
 */
final class ResponseObject {

    enum Type { RESPONSE, FIRST_SEND, TRIGGER }

    final Type type;
    final List<ResponsePath> paths = new ArrayList<>();
    Distribution averageDuration = new Distribution();
    double chance;
    String correspondenceSubject = "";
    String targetSubject = "";
    String inquiryMessage = "";
    String responseMessage = "";
    private List<ResponseObject> alternatives;
    private List<ResponseObject> sequenceParts;
    double uncappedChanceSum;
    private final SiSiSettings settings;
    private final Simulation simulation;

    ResponseObject(Type type, Simulation simulation) {
        this.type = type;
        this.simulation = simulation;
        this.settings = simulation.settings;
    }

    /** Adds another object in sequence: chances multiply, times add up. */
    void integrateInSequence(ResponseObject other) {
        if (alternatives != null) {
            if (sequenceParts == null) sequenceParts = new ArrayList<>();
            sequenceParts.add(other);
            recalculateFromIntegrated();
            return;
        }
        averageDuration.add(other.averageDuration);
        chance *= other.chance;
    }

    /** Adds another object as an alternative: chances add up (at most 100%), times are mixed. */
    void integrateAsAlternative(ResponseObject other) {
        if (alternatives == null) alternatives = new ArrayList<>();
        alternatives.add(other);
        recalculateFromIntegrated();
    }

    private void recalculateFromIntegrated() {
        double sum = 0, weightedMean = 0, weightedSecondMoment = 0, weightedMin = 0, weightedMax = 0;
        double absoluteMin = 0, absoluteMax = 0;
        boolean first = true;
        boolean allKnown = true;
        if (alternatives != null) {
            for (ResponseObject a : alternatives) {
                double p = a.chance;
                Distribution d = a.averageDuration;
                sum += p;
                weightedMean += p * d.mean;
                weightedSecondMoment += p * (d.standardDeviation * d.standardDeviation + d.mean * d.mean);
                weightedMin += p * d.min;
                weightedMax += p * d.max;
                if (first) {
                    absoluteMin = d.min;
                    absoluteMax = d.max;
                    first = false;
                } else {
                    absoluteMin = Math.min(absoluteMin, d.min);
                    absoluteMax = Math.max(absoluteMax, d.max);
                }
                if (!d.known) allKnown = false;
            }
        }
        uncappedChanceSum = sum;
        Distribution result = new Distribution();
        if (sum > 0) {
            result.mean = weightedMean / sum;
            result.standardDeviation = Math.sqrt(Math.max(0, weightedSecondMoment / sum - result.mean * result.mean));
            if (settings.useAbsoluteMinMax()) {
                result.min = absoluteMin;
                result.max = absoluteMax;
            } else {
                result.min = weightedMin / sum;
                result.max = weightedMax / sum;
            }
        }
        double resultingChance = Math.min(1, sum);
        if (sequenceParts != null) {
            for (ResponseObject s : sequenceParts) {
                result.add(s.averageDuration);
                resultingChance *= s.chance;
                if (!s.averageDuration.known) allKnown = false;
            }
        }
        result.known = allKnown;
        averageDuration = result;
        chance = resultingChance;
    }

    void addPathIfNew(ResponsePath path) {
        for (ResponsePath p : paths) if (p.sameAs(path)) return;
        paths.add(path);
    }

    void tryToCalculateChanceAndTime() {
        if (paths.isEmpty() && alternatives != null) {
            recalculateFromIntegrated();
            return;
        }
        averageDuration = Distribution.known();
        if (paths.isEmpty()) return;
        double weightSum = 0;
        chance = 0;
        for (ResponsePath p : paths) {
            p.recalculateChance();
            weightSum += p.chance;
        }
        boolean first = true;
        double minMin = 0, maxMax = 0;
        for (ResponsePath p : paths) {
            if (!p.pathDuration.known) p.calculateTimeAndChance();
            if (averageDuration.known) averageDuration.known = p.pathDuration.known;
            if (weightSum > 0) {
                averageDuration.addWeighted(p.pathDuration, p.chance / weightSum);
            } else {
                averageDuration.addWeighted(p.pathDuration, 0);
                if (simulation.errorReportRun) reportZeroChance(p);
            }
            if (settings.useAbsoluteMinMax()) {
                if (first) {
                    minMin = p.pathDuration.min;
                    maxMax = p.pathDuration.max;
                    first = false;
                } else {
                    minMin = Math.min(minMin, p.pathDuration.min);
                    maxMax = Math.max(maxMax, p.pathDuration.max);
                }
            }
            chance += p.chance;
        }
        if (settings.useAbsoluteMinMax()) {
            averageDuration.min = minMin;
            averageDuration.max = maxMax;
        }
    }

    private void reportZeroChance(ResponsePath p) {
        String message = switch (type) {
            case RESPONSE -> "Warning: 0 Chance Paths in Standard ResponseObject conttacting: "
                    + p.correspondenceSubject + " asking for message: " + p.inquiryMessage;
            case TRIGGER -> "Warning: 0 Chance for path to trigger subject: " + p.triggeredSubject + "  - with message: "
                    + p.responseMessage + " - Correspondent: " + p.correspondenceSubject + " - Inquirey Message: "
                    + p.inquiryMessage;
            case FIRST_SEND -> "Warning: 0 Chance for path to first-send trigger subject: " + p.triggeredSubject
                    + "  - with message: " + p.responseMessage;
        };
        simulation.report(new Finding(Finding.Severity.WARNING, "", "", message));
    }

    void refreshChanceFromPaths() {
        if (paths.isEmpty()) return;  // summing objects and interface definitions have no paths
        double sum = 0;
        for (ResponsePath p : paths) {
            p.recalculateChance();
            sum += p.chance;
        }
        chance = sum;
    }

    void setAllPathsToUnknownDuration() {
        for (ResponsePath p : paths) p.pathDuration.known = false;
    }
}
