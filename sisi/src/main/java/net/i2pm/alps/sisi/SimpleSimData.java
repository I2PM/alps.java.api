package net.i2pm.alps.sisi;

import net.i2pm.alps.snapshot.ElementSnapshot;
import net.i2pm.alps.snapshot.TransitionSnapshot;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Reads the SimpleSim values the ALPS ontology defines (as the Visio add-in exports them) from snapshot elements.
 * Durations become fractions of a day, as in SiSi; chances are fractions (0..1).
 */
final class SimpleSimData {

    static final String ALPS = "http://www.imi.kit.edu/abstract-pass-ont#";
    static final String DURATION_MEAN = ALPS + "hasSimpleSimDurationMeanValue";
    static final String DURATION_DEVIATION = ALPS + "hasSimpleSimDurationDeviation";
    static final String DURATION_MIN = ALPS + "hasSimpleSimDurationMinValue";
    static final String DURATION_MAX = ALPS + "hasSimpleSimDurationMaxValue";
    static final String TRANSMISSION_MEAN = ALPS + "hasSimpleSimTransmissionDurationMeanValue";
    static final String TRANSMISSION_DEVIATION = ALPS + "hasSimpleSimTransmissionDurationDeviation";
    static final String TRANSMISSION_MIN = ALPS + "hasSimpleSimTransmissionDurationMinValue";
    static final String TRANSMISSION_MAX = ALPS + "hasSimpleSimTransmissionDurationMaxValue";
    static final String CHOICE_CHANCE = ALPS + "hasSimpleSimChoiceChance";
    static final String END_STAY_CHANCE = ALPS + "hasSimpleSimEndStayChance";
    static final String BILLED_WAITING_TIME = ALPS + "hasSimpleSimBilledWaitingTime";
    static final String COST_PER_EXECUTION = ALPS + "hasSimpleSimCostPerExecution";
    static final String VSM_TIME_CATEGORY = ALPS + "hasSimpleSimVSMTimeCategory";
    static final String VSM_MESSAGE_TYPE = ALPS + "hasSimpleSimVSMMessageType";
    static final String VSM_SUBJECT_TYPE = ALPS + "hasSimpleSimVSMSubjectType";
    static final String VSM_QUALITY_RATE = ALPS + "hasSimpleSimVSMQualityRate";
    static final String VSM_PROCESS_QUANTITY = ALPS + "hasSimpleSimVSMProcessQuantity";
    static final String VSM_AVAILABILITY = ALPS + "hasSimpleSimVSMAvailability";
    static final String VSM_INVENTORY = ALPS + "hasSimpleSimVSMInventory";

    /** VSM time categories of states, as SiSi numbers them. */
    static final int VSM_STANDARD = 0, VSM_MAIN = 1, VSM_SECONDARY = 2, VSM_WAITING = 3;

    /** The chance SiSi uses for a transition without a choice chance: almost 0, to avoid a true 0. */
    static final double DEFAULT_CHOICE_CHANCE = 0.0000001;

    private static final Pattern DAY_TIME = Pattern.compile(
            "(-)?P(?:(\\d+(?:[.,]\\d+)?)Y)?(?:(\\d+(?:[.,]\\d+)?)M)?(?:(\\d+(?:[.,]\\d+)?)D)?"
                    + "(?:T(?:(\\d+(?:[.,]\\d+)?)H)?(?:(\\d+(?:[.,]\\d+)?)M)?(?:(\\d+(?:[.,]\\d+)?)S)?)?");

    private SimpleSimData() { }

    /**
     * The duration of a state as SiSi reads it ({@code parseStateOrTransition}): mean and deviation; without
     * them but with a max, a uniform distribution between min and max; else min and max default to mean -/+
     * {@code sigmas} deviations (min not below 0).
     */
    static Distribution stateDuration(ElementSnapshot e, int sigmas) {
        return duration(e, DURATION_MEAN, DURATION_DEVIATION, DURATION_MIN, DURATION_MAX, sigmas);
    }

    /** The transmission time of a message specification (same rules as a state's duration). */
    static Distribution transmissionDuration(ElementSnapshot e, int sigmas) {
        return duration(e, TRANSMISSION_MEAN, TRANSMISSION_DEVIATION, TRANSMISSION_MIN, TRANSMISSION_MAX, sigmas);
    }

    private static Distribution duration(ElementSnapshot e, String meanIri, String deviationIri, String minIri,
                                         String maxIri, int sigmas) {
        Distribution d = new Distribution();
        d.mean = days(e, meanIri);
        d.standardDeviation = days(e, deviationIri);
        if (d.mean <= 0 && d.standardDeviation <= 0) {
            double uniformMax = days(e, maxIri);
            double uniformMin = Math.max(0, days(e, minIri));
            if (uniformMax > 0 && uniformMax >= uniformMin) {
                d.min = uniformMin;
                d.max = uniformMax;
                d.mean = (uniformMin + uniformMax) / 2;
                d.standardDeviation = (uniformMax - uniformMin) / Math.sqrt(12);
                d.known = true;
                return d;
            }
        }
        d.max = days(e, maxIri);
        if (!(d.max > 0)) d.max = d.mean + d.standardDeviation * sigmas;
        d.min = days(e, minIri);
        if (!(d.min > 0)) d.min = Math.max(0, d.mean - d.standardDeviation * sigmas);
        d.known = true;
        return d;
    }

    /**
     * The VSM time category of a state: the exported list entry ("Standard", "Main Processing Time", "Secondary
     * Processing Time", "Waiting Time"), as SiSi numbers it.
     */
    static int vsmTimeCategory(ElementSnapshot e) {
        String value = e.value(VSM_TIME_CATEGORY).orElse("").trim().toLowerCase(java.util.Locale.ROOT);
        if (value.startsWith("main")) return VSM_MAIN;
        if (value.startsWith("secondary")) return VSM_SECONDARY;
        if (value.startsWith("waiting") || value.contains("waiting")) return VSM_WAITING;
        if (value.matches("[0-3]")) return Integer.parseInt(value);
        return VSM_STANDARD;
    }

    /** A number stated for the element, if any. */
    static Optional<Double> numberValue(ElementSnapshot e, String propertyIri) {
        return e.value(propertyIri).flatMap(SimpleSimData::number);
    }

    /** A chance (0..1) stated for the element, if any. */
    static Optional<Double> chance(ElementSnapshot e, String propertyIri) {
        return e.value(propertyIri).flatMap(SimpleSimData::number);
    }

    static double costPerExecution(ElementSnapshot e) {
        return e.value(COST_PER_EXECUTION).flatMap(SimpleSimData::number).orElse(0d);
    }

    /** The timeout of a time transition in fractions of a day (0 if it has none or it cannot be read). */
    static double timeout(TransitionSnapshot t) {
        return t.timeout().flatMap(SimpleSimData::parseDays).orElse(0d);
    }

    /**
     * Whether a time transition is a timeout of the duration type, the only type SimpleSim can evaluate:
     * timer transitions, and time transitions of no more specific type. Reminders (calendar or frequency based)
     * are not.
     */
    static boolean isDurationTimeout(TransitionSnapshot t) {
        if (t.kind() != net.i2pm.alps.api.Transition.Kind.TIME) return false;
        return t.typeIris().stream().noneMatch(iri -> iri.contains("Reminder"));
    }

    private static double days(ElementSnapshot e, String propertyIri) {
        return e.value(propertyIri).flatMap(SimpleSimData::parseDays).orElse(0d);
    }

    /**
     * Reads an xsd duration into fractions of a day. Lenient like the Visio add-in, whose exports can contain a
     * decimal comma ({@code PT5M2,4S}). Years count 365 days and months 30.
     */
    static Optional<Double> parseDays(String lexical) {
        Matcher m = DAY_TIME.matcher(lexical.trim());
        if (!m.matches() || lexical.trim().equals("P") || lexical.trim().endsWith("T")) return Optional.empty();
        double days = part(m.group(2)) * 365 + part(m.group(3)) * 30 + part(m.group(4))
                + part(m.group(5)) / 24 + part(m.group(6)) / (24 * 60) + part(m.group(7)) / (24 * 60 * 60);
        return Optional.of(m.group(1) != null ? -days : days);
    }

    private static double part(String number) {
        return number == null ? 0 : Double.parseDouble(number.replace(',', '.'));
    }

    private static Optional<Double> number(String lexical) {
        try {
            return Optional.of(Double.parseDouble(lexical.trim().replace(',', '.')));
        } catch (NumberFormatException e) {
            return Optional.empty();
        }
    }
}
