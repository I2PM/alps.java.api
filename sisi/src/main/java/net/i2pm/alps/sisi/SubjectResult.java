package net.i2pm.alps.sisi;

import java.util.List;
import java.util.Map;

/**
 * What SiSi computed for one subject (what the add-in writes into the subject shape and its Excel report).
 *
 * @param name                   the subject's label (or ID)
 * @param iri                    the subject's IRI
 * @param simulated              whether a path tree could be built (a start state exists and a path ends)
 * @param activeDuration         the time of one run of the subject's behavior, including waiting for messages
 * @param waitingDuration        the part of it spent waiting for messages (inactive time)
 * @param waitingUntilActivation for a subject that starts by receiving: the time until its first message arrives
 *                               (not part of the active duration)
 * @param billedDuration         the time that is billed (states, and the usable share of waiting times)
 * @param costs                  costs per execution
 * @param vsmMainProcessing      the time in states of VSM category "Main Processing Time"
 * @param vsmSecondaryProcessing the time in states of VSM category "Secondary Processing Time"
 * @param vsmWaiting             the time in states of VSM category "Waiting Time", and the usable share of waiting
 * @param category               the subject's element category, or empty
 * @param categoryTimes          the time per element category of the subject's states
 * @param vsmProperties          the subject's VSM values (type, quality rate, process quantity, availability,
 *                               inventory) as written in the model, by name
 * @param responsePathsKnown     whether all the subject's answers to others are known
 * @param firstSendPathsKnown    whether all the subject's first sends are known
 * @param endStateChances        the chance to end in each end state, by state ID
 * @param sumOfEndStateChances   their sum (below 1 if paths are cut off by the recursion depth or lead nowhere)
 * @param pathTreeSize           the number of nodes of the path tree
 * @param pathTreeDepth          the depth of the path tree
 */
public record SubjectResult(String name, String iri, boolean simulated, TimeStats activeDuration,
                            TimeStats waitingDuration, TimeStats waitingUntilActivation, TimeStats billedDuration,
                            CostStats costs, TimeStats vsmMainProcessing, TimeStats vsmSecondaryProcessing,
                            TimeStats vsmWaiting, String category, List<CategoryTime> categoryTimes,
                            Map<String, String> vsmProperties, boolean responsePathsKnown,
                            boolean firstSendPathsKnown, Map<String, Double> endStateChances,
                            double sumOfEndStateChances, int pathTreeSize, int pathTreeDepth) {

    public SubjectResult {
        categoryTimes = List.copyOf(categoryTimes);
        vsmProperties = Map.copyOf(vsmProperties);
        endStateChances = Map.copyOf(endStateChances);
    }
}
