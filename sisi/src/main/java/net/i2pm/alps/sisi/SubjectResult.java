package net.i2pm.alps.sisi;

import java.util.Map;

/**
 * What SiSi computed for one subject.
 *
 * @param name                the subject's label (or ID)
 * @param iri                 the subject's IRI
 * @param simulated           whether a path tree could be built (a start state exists and a path ends)
 * @param activeDuration      the time of one run of the subject's behavior, including waiting for messages
 * @param waitingDuration     the part of it spent waiting for messages
 * @param waitingUntilActivation for a subject that starts by receiving: the time until its first message
 *                            arrives (not part of the active duration)
 * @param billedDuration      the time that is billed (states, and the usable share of waiting times)
 * @param costs               costs per execution
 * @param endStateChances     the chance to end in each end state, by state ID
 * @param sumOfEndStateChances their sum (below 1 if paths are cut off by the recursion depth or lead nowhere)
 * @param pathTreeSize        the number of nodes of the path tree
 * @param pathTreeDepth       the depth of the path tree
 */
public record SubjectResult(String name, String iri, boolean simulated, TimeStats activeDuration,
                            TimeStats waitingDuration, TimeStats waitingUntilActivation, TimeStats billedDuration, CostStats costs,
                            Map<String, Double> endStateChances, double sumOfEndStateChances, int pathTreeSize,
                            int pathTreeDepth) {

    public SubjectResult {
        endStateChances = Map.copyOf(endStateChances);
    }
}
