package net.i2pm.alps.sisi;

import java.util.ArrayList;
import java.util.List;

/**
 * One path through a behavior that ends in sending a message: from receiving an inquiry to sending the response
 * (response path), from the start to a first send (first-send path), or from receiving a message to sending to a
 * third subject (trigger path). The nodes run backwards: the sending state first, the start of the path last.
 * Port of {@code SiSi_ResponsePath}.
 */
final class ResponsePath {

    Distribution pathDuration = new Distribution();
    double chance = 1;
    String correspondenceSubject = "";
    String triggeredSubject = "";
    String inquiryMessage = "";
    String responseMessage = "";
    final List<PathTree> nodes = new ArrayList<>();

    ResponsePath copy() {
        ResponsePath r = new ResponsePath();
        r.correspondenceSubject = correspondenceSubject;
        r.inquiryMessage = inquiryMessage;
        r.responseMessage = responseMessage;
        r.triggeredSubject = triggeredSubject;
        r.chance = chance;
        r.pathDuration = pathDuration.copy();
        r.pathDuration.known = false;  // a cloned path is used in a new context and recalculated
        r.nodes.addAll(nodes);
        return r;
    }

    /** Whether, before its last node, the path receives from the subject without sending to it afterwards. */
    boolean containsReceiveFrom(String subject) {
        boolean result = false;
        for (int i = 0; i < nodes.size() - 1; i++) {
            PathTree p = nodes.get(i);
            if (!result) {
                if (p.isReceivePath() && subject.equals(p.responseContextSubject)) result = true;
            } else if (p.isSendPath() && subject.equals(p.inquiryContextSubject)) {
                result = false;
            }
        }
        return result;
    }

    boolean containsSendTo(String subject) {
        for (int i = 0; i < nodes.size() - 1; i++) {
            PathTree p = nodes.get(i);
            if (p.isSendPath() && subject.equals(p.inquiryContextSubject)) return true;
        }
        return false;
    }

    /** Same correspondence, messages, chance and the same states reached by the same transitions. */
    boolean sameAs(ResponsePath other) {
        if (!correspondenceSubject.equals(other.correspondenceSubject) || !inquiryMessage.equals(other.inquiryMessage)
                || !responseMessage.equals(other.responseMessage) || chance != other.chance
                || nodes.size() != other.nodes.size()) {
            return false;
        }
        for (PathTree p : nodes) {
            boolean found = false;
            for (PathTree o : other.nodes) {
                if (p.state.equals(o.state)) {
                    if (p.input == null && o.input == null) { found = true; break; }
                    if (p.input != null && o.input != null && p.input.equals(o.input)) { found = true; break; }
                }
            }
            if (!found) return false;
        }
        return true;
    }

    /** The product of the chances of all nodes but the last (the start of the path). */
    void recalculateChance() {
        chance = 1;
        for (int i = 0; i < nodes.size() - 1; i++) chance *= nodes.get(i).chance;
    }

    void calculateTimeAndChance() {
        pathDuration = Distribution.known();
        chance = 1;
        boolean knownBeforeLast = true;
        for (int i = 0; i < nodes.size(); i++) {
            PathTree p = nodes.get(i);
            boolean last = i == nodes.size() - 1;
            if (!last) {
                if (!p.internalDuration.known && p.isReceivePath() && p.usedTriggerPath) p.tryToDetermineDuration();
                chance *= p.chance;
                if (pathDuration.known) pathDuration.known = p.resultingWaitingTime.known;
            } else {
                knownBeforeLast = pathDuration.known;
            }
            pathDuration.add(p.internalDuration);
            if (last && !p.internalDuration.known && !correspondenceSubject.isEmpty()) pathDuration.known = knownBeforeLast;
            String subjectOfReceive = p.isReceivePath() ? p.responseContextSubject : "-1";
            if (!correspondenceSubject.equals(subjectOfReceive)) {
                pathDuration.add(p.resultingWaitingTime);
                if (pathDuration.known) pathDuration.known = p.resultingWaitingTime.known;
            }
        }
    }
}
