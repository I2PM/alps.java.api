package net.i2pm.alps.sisi;

import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Transition;
import net.i2pm.alps.snapshot.StateSnapshot;
import net.i2pm.alps.snapshot.TransitionSnapshot;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * One node of SiSi's path tree: a state as reached along one path through a behavior, with the chance of taking
 * this path from the parent, and the times of the state and of everything after it. Port of
 * {@code SiSi_PathTree}. The tree is unrolled, so a state on a loop occurs once per visit, up to the recursion
 * depth.
 * <p>
 * Contexts: a path entered by a receive transition is in the <em>response context</em> of the sender (an answer
 * to it may follow); a path entered by a send transition is in the <em>inquiry context</em> of the receiver
 * (an answer from it may follow). When a send follows, the path back to the matching receive is registered with
 * the subject as a response path, a first-send path or a trigger path. Times are recalculated until they are
 * <em>known</em>: a waiting time for a message is known once the sender's paths to it are.
 */
final class PathTree {

    final SubjectRun run;
    final PathTree parent;
    /** The number of steps from the start of the path to this one, including those of the calling macro states. */
    final int length;
    final StateSnapshot state;
    /** The transition from the parent's state to this state ({@code null} for the root and terminal paths). */
    final TransitionSnapshot input;

    String responseContextSubject = "";
    String responseContextMessage = "";
    String inquiryContextSubject = "";
    String inquiryContextMessage = "";
    SubjectRun inputReceiveCorrespondence;
    double inputReceiveTimeoutChance;
    double inputReceiveUserCancelChance;

    double chance;
    double originalReceiveChance = 1;
    ResponseObject receiveResponseObject;
    private boolean receiveUsesFirstSend;
    private SubjectRun receiveCorrespondence;
    boolean usedTriggerPath;

    final Map<String, PathTree> children = new LinkedHashMap<>();
    boolean terminal;
    boolean cutOffByRecursionDepth;
    /** Only for the model check (further entry points of an extension): registers no response, first-send or trigger paths. */
    boolean checkOnly;
    boolean endState;

    Distribution internalDuration = new Distribution();
    Distribution internalWaitingTime = new Distribution();
    Distribution resultingWaitingTime = new Distribution();
    Distribution overall = new Distribution();
    Distribution overallWaiting = new Distribution();
    Distribution overallBilled = new Distribution();
    Distribution internalBilled = new Distribution();
    CostDistribution overallCost = new CostDistribution();
    double internalCost;
    int vsmType;
    Distribution vsmMain = new Distribution();
    Distribution vsmSecondary = new Distribution();
    Distribution vsmWaiting = new Distribution();
    /** "element type|category name" of the state's element category, or empty. */
    String categoryKey = "";
    /** The time per element category including the subtrees (like the VSM times). */
    Map<String, Distribution> categoryDurations = new LinkedHashMap<>();
    private Distribution ownCategoryDuration;
    private SubjectRun macro;
    private boolean macroCalled;

    private PathTree(SubjectRun run, PathTree parent, StateSnapshot state, TransitionSnapshot input, double chance) {
        this.run = run;
        this.parent = parent;
        this.length = parent == null ? run.simulation.callerPathLength + 1 : parent.length + 1;
        this.state = state;
        this.input = input;
        this.chance = chance;
    }

    static PathTree newRoot(SubjectRun run, StateSnapshot start) {
        return new PathTree(run, null, start, null, 1);
    }

    private static PathTree terminal(SubjectRun run, PathTree parent, double chance) {
        PathTree t = new PathTree(run, parent, null, null, chance);
        t.terminal = true;
        t.overall = Distribution.known();
        t.overallWaiting = Distribution.known();
        t.vsmMain = Distribution.known();
        t.vsmSecondary = Distribution.known();
        t.vsmWaiting = Distribution.known();
        return t;
    }

    Simulation sim() {
        return run.simulation;
    }

    boolean isReceivePath() {
        return input != null && input.kind() == Transition.Kind.RECEIVE;
    }

    boolean isSendPath() {
        return input != null && input.kind() == Transition.Kind.SEND;
    }

    // ---------------------------------------------------------------- building (intialize, createFollowUpPaths)

    /** Builds this path and everything after it; false if it leads nowhere. */
    boolean initialize() {
        sim().countPathStep(length);
        if (occurrences(state) > run.settings.maxRecursionDepth()) {
            // visited too often on this branch without reaching an end: the branch ends here
            cutOffByRecursionDepth = true;
            endState = false;
            internalDuration.known = false;
            tryToDetermineDuration();
            return true;
        }
        endState = state.isEndState() || state.kind() == State.Kind.REFERENCE;
        boolean valid = createFollowUpPaths();
        internalDuration.known = false;
        tryToDetermineDuration();
        return valid;
    }

    private int occurrences(StateSnapshot s) {
        int n = 0;
        for (PathTree p = this; p != null; p = p.parent) if (s.equals(p.state)) n++;
        return n;
    }

    private boolean createFollowUpPaths() {
        var outgoing = state.outgoingTransitions();
        double sumOfChildChances = 0;
        double timeoutChance = 0;
        TransitionSnapshot durationTimeout = null;
        double sumOfUserCancels = 0;
        int numberOfUserCancels = 0;
        int numberOfStandardChoicePaths = 0;
        boolean receiveState = state.kind() == State.Kind.RECEIVE;

        for (TransitionSnapshot t : outgoing) {
            double choiceChance = choiceChance(t);
            sumOfChildChances += choiceChance;
            if (t.kind() == Transition.Kind.TIME && SimpleSimData.isDurationTimeout(t)) {
                if (durationTimeout == null) {
                    durationTimeout = t;
                    timeoutChance = receiveState ? 0 : timeoutChanceForFunctionState(t);
                    sumOfChildChances -= choiceChance;
                } else {
                    run.finding(Finding.Severity.WARNING, state, describe(state)
                            + " - Note: for usefull simulation only duration based timeOut Transition possible ");
                }
            }
            if (t.kind() == Transition.Kind.USER_CANCEL) {
                sumOfUserCancels += choiceChance;
                numberOfUserCancels++;
            }
            if (t.kind() != Transition.Kind.RECEIVE && t.kind() != Transition.Kind.TIME
                    && !(t.kind() == Transition.Kind.USER_CANCEL && receiveState)) {
                numberOfStandardChoicePaths++;
            }
        }
        if (endState && !receiveState) sumOfChildChances += endStayChance();

        boolean equalSplitReported = false;
        Set<String> doTransitionLabels = new HashSet<>();
        Map<String, Set<String>> receivedFrom = new HashMap<>();
        for (TransitionSnapshot t : outgoing) {
            StateSnapshot target = t.target().orElse(null);
            if (target == null) {
                run.finding(Finding.Severity.ERROR, t, "transition: " + describe(t) + " has no target state");
                continue;
            }
            // choice segments: their paths run one after the other, then the segment's follow-up state
            StateSnapshot surroundingPath = choicePathOf(state);
            if (surroundingPath != null && target.kind() != State.Kind.CHOICE_SEGMENT_PATH
                    && !surroundingPath.equals(choicePathOf(target))) {
                run.finding(Finding.Severity.ERROR, state, "Error in State: " + state.name() + " - State is in choice"
                        + " segement path, but target state " + target.name() + " is not in the same choice segment"
                        + " path. This is not allowed!");
            }
            if (target.kind() == State.Kind.CHOICE_SEGMENT) {
                StateSnapshot firstPath = choicePaths(target).stream().findFirst().orElse(null);
                target = firstPath == null ? null : initialStateOfPath(firstPath);
                if (target == null) {
                    run.finding(Finding.Severity.WARNING, state, describe(state) + ". Warning! Found a choice segement"
                            + " but could not find any initial states in any choice segement path");
                    return false;
                }
            } else if (target.kind() == State.Kind.CHOICE_SEGMENT_PATH) {
                StateSnapshot next = nextChoicePath(target);
                target = next == null ? followUpStateOfChoiceSegment(target) : initialStateOfPath(next);
                if (target == null) {
                    if (run.firstVisit(t)) {
                        run.finding(Finding.Severity.ERROR, t, "transition: " + describe(t) + " has no valid target");
                    }
                    continue;
                }
            }
            double choiceChance = choiceChance(t);
            double newChance = 0;
            if (t.kind() == Transition.Kind.RECEIVE) {
                if (sumOfUserCancels >= 0 && sumOfUserCancels <= 1) newChance = (1 - timeoutChance) - sumOfUserCancels;
            } else if (t.kind() == Transition.Kind.USER_CANCEL && receiveState) {
                if (choiceChance >= 0 && choiceChance <= 1) newChance = choiceChance;
            } else if (t.kind() == Transition.Kind.TIME) {
                newChance = timeoutChance > 0 ? timeoutChance : 0;
            } else if (sumOfChildChances > 0) {
                newChance = (choiceChance / sumOfChildChances) * (1 - timeoutChance);
            } else {
                if (numberOfStandardChoicePaths > 0) newChance = (1d / numberOfStandardChoicePaths) * (1 - timeoutChance);
                if (!equalSplitReported) {
                    run.finding(Finding.Severity.WARNING, state, describe(state) + ". Warning! The choice chances of the"
                            + " outgoing transitions sum up to 0 or less. The chances are split equally.");
                    equalSplitReported = true;
                }
            }

            PathTree child = new PathTree(run, this, target, t, newChance);
            child.checkOnly = checkOnly;
            String receiver = "";
            String sentMessage = "";
            if (t.kind() == Transition.Kind.RECEIVE) {
                child.responseContextSubject = SubjectRun.nameOf(t.partner().orElse(null));
                child.responseContextMessage = SubjectRun.nameOf(t.messageType().orElse(null));
                child.inputReceiveTimeoutChance = timeoutChance;
                if (numberOfUserCancels > 0) {
                    if (sumOfUserCancels >= 0 && sumOfUserCancels <= 1) {
                        child.inputReceiveUserCancelChance = sumOfUserCancels;
                    } else {
                        run.finding(Finding.Severity.WARNING, state, describe(state) + ". Warning! The User Cancel"
                                + " Transition Chances add up to more than 100% and cancel any chances of receive.");
                    }
                }
                run.messagesReceivedInSBD.add(child.responseContextMessage);
            }
            if (t.kind() == Transition.Kind.SEND) {
                receiver = SubjectRun.nameOf(t.partner().orElse(null));
                sentMessage = SubjectRun.nameOf(t.messageType().orElse(null));
                child.inquiryContextSubject = receiver;
                child.inquiryContextMessage = sentMessage;
                run.messagesSentInSBD.add(sentMessage);
            }

            boolean valid = child.initialize();
            if (valid) children.put(t.iri(), child);

            // register response, first-send and trigger paths (not for a branch cut off by the recursion depth)
            if (valid && !child.cutOffByRecursionDepth && !checkOnly && t.kind() == Transition.Kind.SEND) {
                if (isInADirectResponseContextFrom(receiver)) {
                    backtraceAndRegisterResponseTime(null, receiver, sentMessage);
                } else {
                    backtraceAndRegisterFirstSendAndTriggerPath(null, receiver, sentMessage);
                    // several answers to one request: registered as a further answer to the last message received
                    if (isInAMultiResponseContextForSubject(receiver)) {
                        backtraceAndRegisterResponseTime(null, receiver, sentMessage);
                    }
                }
            }

            if (run.firstVisit(t)) checkTransition(t, doTransitionLabels, receivedFrom);
        }

        if (endState) {
            double newChance;
            if (receiveState) {
                newChance = 1 - sumOfChildChances;
            } else {
                double stay = endStayChance();
                newChance = stay == 0 ? 0 : stay / sumOfChildChances;
            }
            children.put(state.iri(), terminal(run, this, newChance));
        }

        checkState(outgoing.size());
        if (!children.isEmpty()) run.statesInTree.add(state.iri());
        return !children.isEmpty();
    }

    // ---------------------------------------------------------------- choice segments

    /** The choice segment path a state is directly inside, if any. */
    private static StateSnapshot choicePathOf(StateSnapshot s) {
        return s.containingState().filter(c -> c.kind() == State.Kind.CHOICE_SEGMENT_PATH).orElse(null);
    }

    /** The paths of a choice segment, in IRI order (an export does not keep Visio's list order). */
    private static java.util.List<StateSnapshot> choicePaths(StateSnapshot segment) {
        return segment.innerStates().stream().filter(p -> p.kind() == State.Kind.CHOICE_SEGMENT_PATH).toList();
    }

    private static StateSnapshot nextChoicePath(StateSnapshot path) {
        StateSnapshot segment = path.containingState().orElse(null);
        if (segment == null) return null;
        var paths = choicePaths(segment);
        int i = paths.indexOf(path);
        return i >= 0 && i + 1 < paths.size() ? paths.get(i + 1) : null;
    }

    private StateSnapshot initialStateOfPath(StateSnapshot path) {
        StateSnapshot initial = path.initialInnerState()
                .orElse(path.innerStates().stream().findFirst().orElse(null));
        if (initial == null) {
            run.finding(Finding.Severity.WARNING, path, "Could not find an Initial State in choice segement path: "
                    + path.name() + ". Please make sure that the initial Transition is connected");
        }
        return initial;
    }

    private StateSnapshot followUpStateOfChoiceSegment(StateSnapshot pathOrSegment) {
        StateSnapshot segment = pathOrSegment.kind() == State.Kind.CHOICE_SEGMENT_PATH
                ? pathOrSegment.containingState().orElse(pathOrSegment) : pathOrSegment;
        StateSnapshot result = null;
        for (TransitionSnapshot t : segment.outgoingTransitions()) {
            if (t.kind() != Transition.Kind.DO) continue;
            if (result != null) {
                run.finding(Finding.Severity.WARNING, segment, "Warning: Found more than one outgoing Do Transition"
                        + " after Choice Segement: " + segment.name());
            }
            result = t.target().orElse(null);
            run.firstVisit(t);
        }
        if (result == null) {
            run.finding(Finding.Severity.ERROR, segment, "Could not find a follow up state after Choice Segement "
                    + segment.name() + ". Please make sure that at least one Do transistion leads from the choice"
                    + " segment to another state");
        } else {
            run.statesInTree.add(segment.iri());
        }
        return result;
    }

    /** States of an optional choice segment path may be skipped: they do not count for the minimum time. */
    private boolean isInOptionalChoiceSegmentPath() {
        StateSnapshot path = choicePathOf(state);
        return path != null && path.value(StandardPassIris.OPTIONAL_TO_START).map("true"::equalsIgnoreCase).orElse(false);
    }

    private double choiceChance(TransitionSnapshot t) {
        return SimpleSimData.chance(t, SimpleSimData.CHOICE_CHANCE).orElse(SimpleSimData.DEFAULT_CHOICE_CHANCE);
    }

    private double endStayChance() {
        return SimpleSimData.chance(state, SimpleSimData.END_STAY_CHANCE).orElse(1d);
    }

    private void checkTransition(TransitionSnapshot t, Set<String> doTransitionLabels,
                                 Map<String, Set<String>> receivedFrom) {
        Transition.Kind k = t.kind();
        boolean invalid = switch (state.kind()) {
            case SEND -> k == Transition.Kind.RECEIVE || k == Transition.Kind.DO;
            case RECEIVE -> k == Transition.Kind.SEND || k == Transition.Kind.DO;
            case DO -> k == Transition.Kind.RECEIVE || k == Transition.Kind.SEND;
            default -> false;
        };
        if (invalid) {
            run.finding(Finding.Severity.ERROR, t, describe(state) + " has invalid outgoing Transition: " + describe(t));
        }
        if (k == Transition.Kind.DO && state.kind() == State.Kind.DO) {
            String label = t.label().orElse("");
            if (!doTransitionLabels.add(label)) {
                run.finding(Finding.Severity.WARNING, state, "Do-State: " + describe(state)
                        + " - multiple outgoing Do-Transitions with the same label found (" + label + ")");
            }
        }
        if (k == Transition.Kind.SEND) {
            if (t.partner().isEmpty()) run.finding(Finding.Severity.ERROR, t, "transition: " + describe(t) + " - Missing receiving subject");
            if (t.messageType().isEmpty()) run.finding(Finding.Severity.ERROR, t, "transition: " + describe(t) + " - Missing send message");
        }
        if (k == Transition.Kind.RECEIVE) {
            if (t.partner().isEmpty()) run.finding(Finding.Severity.ERROR, t, "transition: " + describe(t) + " - Missing sending subject");
            if (t.messageType().isEmpty()) {
                run.finding(Finding.Severity.ERROR, t, "transition: " + describe(t) + " - Missing received message");
            } else if (t.partner().isPresent()) {
                String sender = SubjectRun.nameOf(t.partner().get());
                if (!receivedFrom.computeIfAbsent(sender, s -> new HashSet<>()).add(SubjectRun.nameOf(t.messageType().get()))) {
                    run.finding(Finding.Severity.ERROR, state, "receivestate: " + describe(state) + "  - two outgoing"
                            + " transitions with the same receiver/message combination found(" + sender + "/"
                            + SubjectRun.nameOf(t.messageType().get()) + ")");
                }
            }
        }
    }

    private void checkState(int numberOfOutgoing) {
        if (state.kind() == State.Kind.SEND) {
            long sends = state.outgoingTransitions().stream().filter(t -> t.kind() == Transition.Kind.SEND).count();
            if (sends > 1) run.finding(Finding.Severity.ERROR, state, describe(state) + " - send states must have only one outgoing send transition!");
            if (sends == 0) run.finding(Finding.Severity.ERROR, state, describe(state) + " - send states must have at least one out-going send transition.");
            long failed = state.outgoingTransitions().stream().filter(t -> t.kind() == Transition.Kind.SENDING_FAILED).count();
            if (failed > 1) run.finding(Finding.Severity.WARNING, state, describe(state) + " - send states should have only one outgoing sending failed transition!");
        }
        if (state.kind() == State.Kind.RECEIVE && numberOfOutgoing == 0) {
            run.finding(Finding.Severity.ERROR, state, describe(state) + " - receive states must have at least one out-going receive transition.");
        }
    }

    // ---------------------------------------------------------------- timeouts

    private double timeoutChanceForFunctionState(TransitionSnapshot timeout) {
        Distribution d = SimpleSimData.stateDuration(state, run.settings.sigmasForMinMax());
        double timeoutTime = SimpleSimData.timeout(timeout);
        if (d.max < timeoutTime) {
            if (d.mean > 0) {
                run.finding(Finding.Severity.WARNING, state, "Warning! State: " + describe(state)
                        + ".  With current Settings Max time Value < timeOutValue! time-out branch will not be counted");
            }
            return 0;
        }
        double sigma = d.standardDeviation;
        if (sigma <= 0) sigma = (d.max - d.mean) / run.settings.sigmasForMinMax();
        if (timeoutTime == 0) {
            run.finding(Finding.Severity.WARNING, timeout, "Found Time Transition with 0 Time in State: " + describe(state));
        }
        if (sigma > 0) return normalUpperTailChance((timeoutTime - d.mean) / sigma);
        return d.mean > timeoutTime ? 1 : 0;
    }

    double chanceOfExceeding(Distribution duration, double time) {
        double result = 0;
        double sigma = duration.standardDeviation;
        int sigmas = run.settings.sigmasForMinMax();
        if (sigma <= 0 && sigmas > 0) {
            if (duration.max > duration.mean) sigma = (duration.max - duration.mean) / sigmas;
            else if (duration.min < duration.mean) sigma = (duration.mean - duration.min) / sigmas;
        }
        if (sigma > 0) result = normalUpperTailChance((time - duration.mean) / sigma);
        else if (duration.mean > time) result = 1;
        if (duration.max >= duration.mean && duration.max <= time) result = 0;
        if (duration.min <= duration.mean && duration.min > time) result = 1;
        return result;
    }

    /** Upper tail P(Z > x) of the standard normal distribution (Abramowitz/Stegun 26.2.17), as in SiSi. */
    static double normalUpperTailChance(double x) {
        double absX = Math.abs(x);
        double result = 0;
        if (absX < 37) {
            double t = 1 / (1 + 0.2316419 * absX);
            double polynomial = 1.330274429;
            polynomial = -1.821255978 + t * polynomial;
            polynomial = 1.781477937 + t * polynomial;
            polynomial = -0.356563782 + t * polynomial;
            polynomial = 0.31938153 + t * polynomial;
            polynomial = t * polynomial;
            double density = Math.exp(-absX * absX / 2) / Math.sqrt(2 * 3.14159265358979);
            result = density * polynomial;
        }
        return x < 0 ? 1 - result : result;
    }

    private boolean isTimeoutPathOfReceiveState() {
        return parent != null && parent.parent != null && parent.state != null
                && parent.state.kind() == State.Kind.RECEIVE && input != null && SimpleSimData.isDurationTimeout(input);
    }

    // ---------------------------------------------------------------- the tree's times and chances (tryTodeterminTreeDuration)

    void refreshOriginalReceiveChance() {
        if (receiveResponseObject == null) return;
        receiveResponseObject.refreshChanceFromPaths();
        originalReceiveChance = receiveResponseObject.chance;
        if (receiveUsesFirstSend && receiveCorrespondence != null) {
            originalReceiveChance *= receiveCorrespondence.activationChanceSeenFrom(run.name, null);
        }
    }

    void tryToDetermineTreeDuration() {
        double sumOfReceiveChances = 0;
        double receiveTimeoutChance = 0;
        double receiveUserCancelChance = 0;
        boolean hasReceiveChild = false;
        PathTree terminalChild = null;
        PathTree timeoutChild = null;
        for (PathTree c : children.values()) {
            if (!c.overall.known) c.tryToDetermineTreeDuration();
            if (c.isReceivePath()) {
                c.refreshOriginalReceiveChance();
                sumOfReceiveChances += c.originalReceiveChance;
                receiveTimeoutChance = c.inputReceiveTimeoutChance;
                receiveUserCancelChance = c.inputReceiveUserCancelChance;
                hasReceiveChild = true;
            }
            if (c.terminal) terminalChild = c;
            if (timeoutChild == null && c.input != null && SimpleSimData.isDurationTimeout(c.input)) timeoutChild = c;
        }
        boolean useReceiveTimeout = hasReceiveChild && timeoutChild != null && parent != null;
        double receiveTimeoutTime = 0;
        if (useReceiveTimeout) {
            receiveTimeoutChance = 0;
            receiveTimeoutTime = SimpleSimData.timeout(timeoutChild.input);
        }
        double remaining = (1 - receiveTimeoutChance) - receiveUserCancelChance;
        if (remaining < 0) {
            remaining = 0;
            if (sim().errorReportRun) {
                run.finding(Finding.Severity.WARNING, state, "Warning: timeout and user cancel chances of state "
                        + state.name() + " add up to more than 100%");
            }
        }
        double sumInTime = 0;
        for (PathTree c : children.values()) {
            if (!c.isReceivePath()) continue;
            if (sumOfReceiveChances > 0) {
                if (terminalChild == null || sumOfReceiveChances > 1) {
                    c.chance = (c.originalReceiveChance / sumOfReceiveChances) * remaining;
                } else {
                    c.chance = c.originalReceiveChance * remaining;
                }
            } else {
                c.chance = 0;
                if (sim().errorReportRun) {
                    run.finding(Finding.Severity.WARNING, state, "Warning: 0% chance for receiving after state: "
                            + state.label().orElse(state.name()) + "(" + state.name() + ")");
                }
            }
            if (useReceiveTimeout) {
                c.chance *= 1 - chanceOfExceeding(c.resultingWaitingTime, receiveTimeoutTime);
                sumInTime += c.chance;
            }
        }
        if (terminalChild != null && hasReceiveChild) {
            terminalChild.chance = sumOfReceiveChances < 1 ? (1 - sumOfReceiveChances) * remaining : 0;
        }
        if (useReceiveTimeout) {
            if (terminalChild != null) terminalChild.chance = 0;
            timeoutChild.chance = Math.max(0, remaining - sumInTime);
        }

        if (parent == null && !run.waitingUntilActivation.known) determineWaitingUntilActivation();
        tryToDetermineDuration();
    }

    /** For the root: how long the subject waits for the message that starts it (a first send of another subject). */
    private void determineWaitingUntilActivation() {
        if (state.kind() != State.Kind.RECEIVE) {
            run.waitingUntilActivation.known = true;
            return;
        }
        run.waitingUntilActivation.known = true;
        if (children.isEmpty()) return;
        boolean absolute = run.settings.useAbsoluteMinMax();
        run.previousSumOfIncomingFirstSendChances = run.sumOfIncomingFirstSendChances;
        run.sumOfIncomingFirstSendChances = 0;
        for (PathTree c : children.values()) {
            if (c.inputReceiveCorrespondence == null && c.isReceivePath()) {
                c.inputReceiveCorrespondence = sim().subject(c.responseContextSubject);
            }
            if (c.inputReceiveCorrespondence != null) {
                run.sumOfIncomingFirstSendChances += activationFactor(c);
            }
        }
        if (run.sumOfIncomingFirstSendChances != run.previousSumOfIncomingFirstSendChances) {
            invalidateSubjectsActivatedByMe();
        }
        boolean newSet = false;
        boolean first = true;
        double minMin = 0, maxMax = 0;
        for (PathTree c : children.values()) {
            SubjectRun correspondence = c.inputReceiveCorrespondence;
            if (correspondence == null) continue;
            ResponseObject firstSend = correspondence.firstSendObject(run.name, c.responseContextMessage);
            if (!newSet) {
                run.waitingUntilActivationPrevious = run.waitingUntilActivation;
                run.waitingUntilActivation = Distribution.known();
                newSet = true;
            }
            if (firstSend != null) {
                double factor = activationFactor(c);
                c.chance = run.sumOfIncomingFirstSendChances == 0 ? 1 : factor / run.sumOfIncomingFirstSendChances;
                Distribution d = firstSend.averageDuration.copy();
                Distribution transmission = sim().transmissionTime(c.responseContextMessage);
                if (transmission != null) d.add(transmission);
                run.waitingUntilActivation.addAlternative(d, c.chance);
                if (absolute) {
                    if (first) {
                        minMin = d.min;
                        maxMax = d.max;
                        first = false;
                    } else {
                        minMin = Math.min(minMin, d.min);
                        maxMax = Math.max(maxMax, d.max);
                    }
                }
            } else {
                run.waitingUntilActivation.known = false;
                if (sim().errorReportRun) {
                    if (c.responseContextMessage.isEmpty()) {
                        run.finding(Finding.Severity.ERROR, state, "initial receive state: " + state.name()
                                + " - Missing receive Message Name.");
                    } else {
                        run.finding(Finding.Severity.WARNING, state, "initial receive state: " + state.name()
                                + " - could not get a first send time from: " + c.responseContextSubject
                                + " asking for message: " + c.responseContextMessage + " (May not be send?)");
                    }
                }
            }
        }
        if (absolute) {
            run.waitingUntilActivation.min = minMin;
            run.waitingUntilActivation.max = maxMax;
        }
        boolean changed = run.waitingUntilActivationPrevious == null
                || run.waitingUntilActivation.mean != run.waitingUntilActivationPrevious.mean;
        if (changed) invalidateSubjectsActivatedByMe();
        run.waitingUntilActivation.known = activationKnownForAllReceivePaths();
    }

    /**
     * Whether the waiting time until activation is known: for every receive path of the start state, the sender
     * and its first send are known. (SiSi used to judge only the last child path; for a start state that is also an
     * end state that is the stay path without a sender, so the time never became known. Fixed in SiSi as well.)
     */
    private boolean activationKnownForAllReceivePaths() {
        boolean found = false;
        for (PathTree c : children.values()) {
            if (!c.isReceivePath()) continue;
            found = true;
            SubjectRun correspondence = c.inputReceiveCorrespondence;
            if (correspondence == null) return false;
            ResponseObject firstSend = correspondence.firstSendObject(run.name, c.responseContextMessage);
            if (firstSend == null) return false;
            if (!(correspondence.waitingUntilActivation.known && firstSend.averageDuration.known)) return false;
        }
        return found;
    }

    private double activationFactor(PathTree c) {
        SubjectRun correspondence = c.inputReceiveCorrespondence;
        ResponseObject firstSend = correspondence.firstSendObject(run.name, c.responseContextMessage);
        if (firstSend == null) return 0;
        if (correspondence.isActivatedBy(run.name, null)) {
            if (sim().errorReportRun) {
                run.finding(Finding.Severity.NOTE, state, "Note: this subject and " + correspondence.name
                        + " are (possibly indirectly) initializing each other. This may be okay, but could also be an"
                        + " untraceable error and it makes tracing activation chances difficult.");
            }
            return correspondence.sumOfIncomingFirstSendChancesWithoutInfluenceFrom(run.name, null);
        }
        return firstSend.chance * correspondence.sumOfIncomingFirstSendChances;
    }

    private void invalidateSubjectsActivatedByMe() {
        for (String subjectName : run.firstSendPaths.keySet()) {
            SubjectRun other = sim().subject(subjectName);
            if (other != null && other.isActivatedBy(run.name, null)) {
                other.waitingUntilActivation.known = false;
                if (other.root != null) other.root.overall.known = false;
            }
        }
    }

    // ---------------------------------------------------------------- the state's times (tryToDeterminDuration)

    void tryToDetermineDuration() {
        if (overall.known) return;
        if (!internalDuration.known) {
            internalDuration = SimpleSimData.stateDuration(state, run.settings.sigmasForMinMax());
            internalDuration.known = true;
            internalCost = SimpleSimData.costPerExecution(state);
            vsmType = SimpleSimData.vsmTimeCategory(state);
            categoryKey = sim().categoryKeyOf(state);
            if (state.macroBehavior().isPresent()) {
                macroCalled = true;
                macro = run.macro(state.macroBehavior().get(), state, length);
                if (macro != null) {
                    if (macro.root != null) {
                        internalDuration.add(macro.root.overall);
                        internalDuration.known = macro.root.overall.known;
                    } else {
                        internalDuration.known = false;
                    }
                }
            } else if (state.kind() == State.Kind.MACRO && !macroCalled) {
                run.finding(Finding.Severity.NOTE, state, "Note: No corresponding Macro Behavior could be found in"
                        + " this model for call in state: " + describe(state) + " - this is normal for simple model check.");
                macroCalled = true;
            }
            // an optional choice segment path may be skipped: mean and max stay, the minimum is 0
            if (isInOptionalChoiceSegmentPath()) internalDuration.min = 0;
        }

        if (isReceivePath()) {
            if (!resultingWaitingTime.known) determineWaitingForMessage();
        } else {
            if (isTimeoutPathOfReceiveState()) resultingWaitingTime = Distribution.exactly(SimpleSimData.timeout(input));
            resultingWaitingTime.known = true;
        }
        getDurationIncludingSubtrees();
    }

    /** The waiting time after a receive transition: from the sender's response, trigger or first-send paths. */
    private void determineWaitingForMessage() {
        String subjectName = responseContextSubject;
        String receivedMessage = responseContextMessage;
        SubjectRun correspondence = sim().subject(subjectName);
        String lastMessageSent = determineLastMessageSentTo(subjectName);
        if (correspondence == null) {
            if (parent.parent != null) {
                resultingWaitingTime.known = false;
                if (sim().errorReportRun) {
                    run.finding(Finding.Severity.WARNING, input, "receive transition: " + input.name()
                            + " - could not find a corresponiding Subject: " + subjectName);
                }
            }
            return;
        }
        ResponseObject response = correspondence.responseObject(run.name, lastMessageSent, receivedMessage);
        for (int i = 1; response == null && i <= Simulation.MAXIMUM_RESPONSE_CONTEXT_SKIPS; i++) {
            lastMessageSent = determinePreviousToLastMessageSentTo(subjectName, i, 0);
            response = correspondence.responseObject(run.name, lastMessageSent, receivedMessage);
        }
        usedTriggerPath = false;
        if (response == null && shouldUseTriggerSearch()) {
            response = correspondence.findTriggerSendObject(run.name, run.name, receivedMessage, null);
            if (response != null) {
                usedTriggerPath = true;
                run.usingTrigger = true;
                if (response.averageDuration.known && response.averageDuration.mean < response.averageDuration.min) {
                    response.averageDuration.known = false;
                }
            }
        }
        boolean usedFirstSend = false;
        if (response == null) {
            response = correspondence.firstSendObject(run.name, receivedMessage);
            usedFirstSend = response != null;
        }
        if (response != null) {
            originalReceiveChance = response.chance;
            receiveResponseObject = response;
            receiveUsesFirstSend = usedFirstSend;
            receiveCorrespondence = correspondence;
            if (usedFirstSend) originalReceiveChance *= correspondence.activationChanceSeenFrom(run.name, null);
            Distribution inquiry = sim().transmissionTime(lastMessageSent);
            Distribution incoming = sim().transmissionTime(receivedMessage);
            Distribution fromSendToReply = new Distribution();
            fromSendToReply.add(inquiry == null ? new Distribution() : inquiry);
            fromSendToReply.add(response.averageDuration);
            fromSendToReply.add(incoming == null ? new Distribution() : incoming);
            Distribution ownTime = parent.determineTimeToGetHere(correspondence, lastMessageSent, usedTriggerPath, 0);
            resultingWaitingTime = fromSendToReply.minus(ownTime);
            resultingWaitingTime.known = response.averageDuration.known && ownTime.known;
        } else {
            resultingWaitingTime.known = false;
            if (sim().errorReportRun) {
                if (receivedMessage.isEmpty()) {
                    run.finding(Finding.Severity.ERROR, input, "receive transition: " + input.name() + " - Missing Message Name.");
                } else if (!parent.state.equals(run.startState()) && !isGuardReceiveState(parent.state)) {
                    if (lastMessageSent.isEmpty()) lastMessageSent = determineLastMessageSentTo(subjectName);
                    run.finding(Finding.Severity.WARNING, input, "receive transition: " + input.name()
                            + " - could not get a response from: " + subjectName + " asking for message: "
                            + receivedMessage + " - in response to message: " + lastMessageSent);
                }
            }
        }
    }

    /** Guard receive states are not classical waiting states. */
    private static boolean isGuardReceiveState(StateSnapshot s) {
        return s.typeIris().stream().anyMatch(t -> t.endsWith("GuardReceiveState"));
    }

    private boolean shouldUseTriggerSearch() {
        for (PathTree p = this; p != null; p = p.parent) if (p.state.kind() == State.Kind.SEND) return true;
        return false;
    }

    Distribution determineTimeToGetHere(SubjectRun correspondence, String lastMessageSent, boolean considerTrigger,
                                        int depth) {
        Distribution result = new Distribution();
        result.add(internalDuration);
        result.known = internalDuration.known;
        if (considerTrigger) {
            // with a trigger path only the time since the previous send counts (as in SiSi, not added up)
            if (parent != null && !isSendPath()) parent.determineTimeToGetHere(correspondence, lastMessageSent, true, depth + 1);
        } else if (!(inquiryContextSubject.equals(correspondence.name) && inquiryContextMessage.equals(lastMessageSent))) {
            if (isReceivePath() && responseContextSubject.equals(correspondence.name)) {
                result.add(resultingWaitingTime);
                if (result.known) result.known = resultingWaitingTime.known;
            }
            if (parent != null) {
                Distribution before = parent.determineTimeToGetHere(correspondence, lastMessageSent, false, depth + 1);
                result.add(before);
                if (result.known) result.known = before.known;
            } else if (depth > 0 && lastMessageSent.isEmpty()) {
                result.add(run.waitingUntilActivation);
                if (result.known) result.known = run.waitingUntilActivation.known;
            }
        }
        return result;
    }

    String determineLastMessageSentTo(String subjectName) {
        if (inquiryContextSubject.equals(subjectName)) return inquiryContextMessage;
        return parent == null ? "" : parent.determineLastMessageSentTo(subjectName);
    }

    private String determinePreviousToLastMessageSentTo(String subjectName, int toSkip, int skipped) {
        if (inquiryContextSubject.equals(subjectName)) {
            if (skipped < toSkip) {
                return parent == null ? "" : parent.determinePreviousToLastMessageSentTo(subjectName, toSkip, skipped + 1);
            }
            return inquiryContextMessage;
        }
        if (skipped > 0 && isReceivePath() && responseContextSubject.equals(subjectName)) return "";
        return parent == null ? "" : parent.determinePreviousToLastMessageSentTo(subjectName, toSkip, skipped);
    }

    // ---------------------------------------------------------------- contexts

    boolean isInADirectResponseContextFrom(String subjectName) {
        if (responseContextSubject.equals(subjectName)) return true;
        if (parent != null && !inquiryContextSubject.equals(subjectName)) return parent.isInADirectResponseContextFrom(subjectName);
        return false;
    }

    boolean isInAMultiResponseContextForSubject(String subjectName) {
        if (responseContextSubject.equals(subjectName)) return true;
        return parent != null && parent.isInAMultiResponseContextForSubject(subjectName);
    }

    boolean currentlyInInquiryContextFrom(String subjectName) {
        if (parent == null) return false;
        if (inquiryContextSubject.equals(subjectName)) return true;
        if (responseContextSubject.equals(subjectName)) return false;
        return parent.currentlyInInquiryContextFrom(subjectName);
    }

    // ---------------------------------------------------------------- registering paths

    void backtraceAndRegisterResponseTime(ResponsePath path, String receivingSubject, String responseMessage) {
        ResponsePath mine;
        if (path == null) {
            mine = new ResponsePath();
            mine.pathDuration = internalDuration.copy();
            mine.pathDuration.known = internalDuration.known;
        } else {
            mine = path;
            mine.pathDuration.add(internalDuration);
            if (isSendPath() && receivingSubject.equals(responseContextSubject)
                    && responseMessage.equals(inquiryContextMessage)) {
                return;
            }
        }
        mine.nodes.add(this);
        mine.chance = chance * mine.chance;
        if (!resultingWaitingTime.known) mine.pathDuration.known = false;
        if (receivingSubject.equals(responseContextSubject)) {
            mine.inquiryMessage = responseContextMessage;
            mine.correspondenceSubject = responseContextSubject;
            mine.responseMessage = responseMessage;
            run.addResponsePath(mine);
        } else if (parent != null) {
            parent.backtraceAndRegisterResponseTime(mine, receivingSubject, responseMessage);
        }
    }

    void backtraceAndRegisterFirstSendAndTriggerPath(ResponsePath path, String receivingSubject, String message) {
        if (!internalDuration.known) {
            internalDuration = SimpleSimData.stateDuration(state, run.settings.sigmasForMinMax());
            internalDuration.known = true;
        }
        ResponsePath mine;
        if (path == null) {
            mine = new ResponsePath();
            mine.pathDuration = internalDuration.copy();
            mine.pathDuration.known = internalDuration.known;
        } else {
            if (isSendPath() && inquiryContextSubject.equals(receivingSubject)) return;
            mine = path;
            mine.pathDuration.add(internalDuration);
        }
        mine.nodes.add(this);
        mine.chance = chance * mine.chance;
        if (!resultingWaitingTime.known) mine.pathDuration.known = false;
        if (parent == null) {
            mine.triggeredSubject = receivingSubject;
            mine.responseMessage = message;
            run.addFirstSendPath(mine);
            return;
        }
        if (parent.parent != null && isReceivePath() && !receivingSubject.equals(responseContextSubject)
                && !currentlyInInquiryContextFrom(responseContextSubject)
                && !mine.containsReceiveFrom(responseContextSubject) && !mine.containsSendTo(responseContextSubject)) {
            ResponsePath trigger = mine.copy();
            trigger.correspondenceSubject = responseContextSubject;
            trigger.inquiryMessage = responseContextMessage;
            trigger.triggeredSubject = receivingSubject;
            trigger.responseMessage = message;
            run.addTriggerPath(trigger);
        }
        parent.backtraceAndRegisterFirstSendAndTriggerPath(mine, receivingSubject, message);
    }

    /** In the first round, paths that used a trigger time are recalculated ({@code setPathsWithTriggerUsedToUnknown}). */
    boolean setPathsWithTriggerUsedToUnknown() {
        boolean result = false;
        for (PathTree c : children.values()) {
            if (!c.terminal && c.setPathsWithTriggerUsedToUnknown()) {
                result = true;
                overall.known = false;
            }
        }
        if (usedTriggerPath) {
            result = true;
            overall.known = false;
            resultingWaitingTime.known = false;
            internalDuration.known = false;
        }
        return result;
    }

    // ---------------------------------------------------------------- times including the subtrees (getDurationIncludingSubtrees)

    Distribution getDurationIncludingSubtrees() {
        if (overall.known) return overall;
        boolean absolute = run.settings.useAbsoluteMinMax();
        boolean countsWaiting = parent != null && parent.parent != null;

        overall = Distribution.known();
        overallWaiting = Distribution.known();
        overallBilled = Distribution.known();
        internalBilled = Distribution.known();
        vsmMain = Distribution.known();
        vsmSecondary = Distribution.known();
        vsmWaiting = Distribution.known();
        overall.add(internalDuration);
        switch (vsmType) {
            case SimpleSimData.VSM_MAIN -> vsmMain.add(internalDuration);
            case SimpleSimData.VSM_SECONDARY -> vsmSecondary.add(internalDuration);
            case SimpleSimData.VSM_WAITING -> vsmWaiting.add(internalDuration);
            default -> { }
        }
        if (parent != null) {
            if (countsWaiting) {
                overall.add(resultingWaitingTime);
                overallWaiting.add(resultingWaitingTime);
            }
            overall.known = overall.known && resultingWaitingTime.known;
        }

        // element categories: the time in this state (with its waiting time, as in the overall duration)
        categoryDurations = new LinkedHashMap<>();
        ownCategoryDuration = null;
        if (!categoryKey.isEmpty()) {
            ownCategoryDuration = Distribution.known();
            ownCategoryDuration.add(internalDuration);
            if (countsWaiting) ownCategoryDuration.add(resultingWaitingTime);
            categoryDurations.put(categoryKey, ownCategoryDuration.copy());
        }

        boolean macroHasRoot = macro != null && macro.root != null;
        if (state.kind() == State.Kind.DO || state.kind() == State.Kind.SEND || state.kind() == State.Kind.MACRO) {
            if (!macroHasRoot) {
                overallBilled.add(internalDuration);
                internalBilled.add(internalDuration);
            } else {
                Distribution own = internalDuration.copy();
                own.subtract(macro.root.overall);
                internalBilled.add(macro.root.overallBilled);
                internalBilled.add(own);
                overallBilled.add(internalBilled);
            }
        } else if (state.kind() == State.Kind.RECEIVE) {
            determineInternalWaitingTime(absolute);
            double weight = SimpleSimData.chance(state, SimpleSimData.BILLED_WAITING_TIME).orElse(0d);
            weight = Math.max(0, Math.min(1, weight));
            if (parent != null) {
                overallBilled.addWeighted(internalWaitingTime, weight);
                internalBilled.addWeighted(internalWaitingTime, weight);
                vsmWaiting.addWeighted(internalWaitingTime, weight);
            }
            overallBilled.addWeighted(internalDuration, weight);
            internalBilled.addWeighted(internalDuration, weight);
        }

        overallCost = CostDistribution.of(internalCost);
        if (macroHasRoot) overallCost.add(macro.root.overallCost);
        double internalMinCost = overallCost.min;
        double internalMaxCost = overallCost.max;

        double minMin = 0, maxMax = 0, minMinWait = 0, maxMaxWait = 0, minMinBilled = 0, maxMaxBilled = 0;
        double minMinCost = 0, maxMaxCost = 0;
        double minMinMain = 0, maxMaxMain = 0, minMinSecondary = 0, maxMaxSecondary = 0, minMinVsmWait = 0, maxMaxVsmWait = 0;
        if (!children.isEmpty()) {
            boolean first = true;
            overall.beginAlternatives();
            overallWaiting.beginAlternatives();
            overallBilled.beginAlternatives();
            vsmMain.beginAlternatives();
            vsmSecondary.beginAlternatives();
            vsmWaiting.beginAlternatives();
            overallCost.beginAlternatives();
            for (Distribution category : categoryDurations.values()) category.beginAlternatives();
            for (PathTree c : children.values()) {
                Distribution d = c.getDurationIncludingSubtrees();
                overall.addAlternative(d, c.chance);
                overallWaiting.addAlternative(c.overallWaiting, c.chance);
                overallBilled.addAlternative(c.overallBilled, c.chance);
                vsmMain.addAlternative(c.vsmMain, c.chance);
                vsmSecondary.addAlternative(c.vsmSecondary, c.chance);
                vsmWaiting.addAlternative(c.vsmWaiting, c.chance);
                overallCost.addAlternative(c.overallCost, c.chance);
                addCategoryAlternativesOf(c);
                if (absolute) {
                    if (first) {
                        minMin = d.min; maxMax = d.max;
                        minMinWait = c.overallWaiting.min; maxMaxWait = c.overallWaiting.max;
                        minMinBilled = c.overallBilled.min; maxMaxBilled = c.overallBilled.max;
                        minMinMain = c.vsmMain.min; maxMaxMain = c.vsmMain.max;
                        minMinSecondary = c.vsmSecondary.min; maxMaxSecondary = c.vsmSecondary.max;
                        minMinVsmWait = c.vsmWaiting.min; maxMaxVsmWait = c.vsmWaiting.max;
                        minMinCost = c.overallCost.min; maxMaxCost = c.overallCost.max;
                        first = false;
                    } else {
                        minMin = Math.min(minMin, d.min); maxMax = Math.max(maxMax, d.max);
                        minMinWait = Math.min(minMinWait, c.overallWaiting.min); maxMaxWait = Math.max(maxMaxWait, c.overallWaiting.max);
                        minMinBilled = Math.min(minMinBilled, c.overallBilled.min); maxMaxBilled = Math.max(maxMaxBilled, c.overallBilled.max);
                        minMinMain = Math.min(minMinMain, c.vsmMain.min); maxMaxMain = Math.max(maxMaxMain, c.vsmMain.max);
                        minMinSecondary = Math.min(minMinSecondary, c.vsmSecondary.min); maxMaxSecondary = Math.max(maxMaxSecondary, c.vsmSecondary.max);
                        minMinVsmWait = Math.min(minMinVsmWait, c.vsmWaiting.min); maxMaxVsmWait = Math.max(maxMaxVsmWait, c.vsmWaiting.max);
                        minMinCost = Math.min(minMinCost, c.overallCost.min); maxMaxCost = Math.max(maxMaxCost, c.overallCost.max);
                    }
                }
            }
        }
        if (absolute) {
            if (countsWaiting) {
                overall.min = minMin + internalDuration.min + resultingWaitingTime.min;
                overall.max = maxMax + internalDuration.max + resultingWaitingTime.max;
                overallWaiting.min = minMinWait + resultingWaitingTime.min;
                overallWaiting.max = maxMaxWait + resultingWaitingTime.max;
            } else {
                overall.min = minMin + internalDuration.min;
                overall.max = maxMax + internalDuration.max;
                overallWaiting.min = minMinWait;
                overallWaiting.max = maxMaxWait;
            }
            overallBilled.min = minMinBilled + internalBilled.min;
            overallBilled.max = maxMaxBilled + internalBilled.max;
            // as in SiSi: only the VSM time of the state's own category gets absolute min/max
            switch (vsmType) {
                case SimpleSimData.VSM_MAIN -> {
                    vsmMain.min = minMinMain + internalDuration.min;
                    vsmMain.max = maxMaxMain + internalDuration.max;
                }
                case SimpleSimData.VSM_SECONDARY -> {
                    vsmSecondary.min = minMinSecondary + internalDuration.min;
                    vsmSecondary.max = maxMaxSecondary + internalDuration.max;
                }
                case SimpleSimData.VSM_WAITING -> {
                    vsmWaiting.min = minMinVsmWait + internalDuration.min + resultingWaitingTime.min;
                    vsmWaiting.max = maxMaxVsmWait + internalDuration.max + resultingWaitingTime.max;
                }
                default -> { }
            }
            overallCost.min = minMinCost + internalMinCost;
            overallCost.max = maxMaxCost + internalMaxCost;
            if (!children.isEmpty()) setAbsoluteCategoryMinMax();
        }
        return overall;
    }

    private void addCategoryAlternativesOf(PathTree child) {
        for (Map.Entry<String, Distribution> e : child.categoryDurations.entrySet()) {
            Distribution mine = categoryDurations.get(e.getKey());
            if (mine == null) {
                mine = Distribution.known();
                mine.beginAlternatives();
                categoryDurations.put(e.getKey(), mine);
            }
            mine.addAlternative(e.getValue(), child.chance);
        }
    }

    private void setAbsoluteCategoryMinMax() {
        for (Map.Entry<String, Distribution> e : categoryDurations.entrySet()) {
            boolean first = true;
            double minMin = 0, maxMax = 0;
            for (PathTree c : children.values()) {
                Distribution d = c.categoryDurations.get(e.getKey());
                double childMin = d == null ? 0 : d.min;
                double childMax = d == null ? 0 : d.max;
                if (first) {
                    minMin = childMin;
                    maxMax = childMax;
                    first = false;
                } else {
                    minMin = Math.min(minMin, childMin);
                    maxMax = Math.max(maxMax, childMax);
                }
            }
            if (e.getKey().equals(categoryKey) && ownCategoryDuration != null) {
                e.getValue().min = minMin + ownCategoryDuration.min;
                e.getValue().max = maxMax + ownCategoryDuration.max;
            } else {
                e.getValue().min = minMin;
                e.getValue().max = maxMax;
            }
        }
    }

    private void determineInternalWaitingTime(boolean absolute) {
        internalWaitingTime = new Distribution();
        if (parent == null || children.isEmpty()) return;
        boolean first = true;
        double minMin = 0, maxMax = 0;
        for (PathTree c : children.values()) {
            internalWaitingTime.addAlternative(c.resultingWaitingTime, c.chance);
            if (absolute) {
                if (first) {
                    minMin = c.resultingWaitingTime.min;
                    maxMax = c.resultingWaitingTime.max;
                    first = false;
                } else {
                    minMin = Math.min(minMin, c.resultingWaitingTime.min);
                    maxMax = Math.max(maxMax, c.resultingWaitingTime.max);
                }
            }
        }
        if (absolute) {
            internalWaitingTime.min = minMin;
            internalWaitingTime.max = maxMax;
        }
    }

    // ---------------------------------------------------------------- end state chances

    void sumUpChancesForPathsToEndState(double chanceSoFar, Map<StateSnapshot, Double> result) {
        if (terminal) {
            result.merge(parent.state, chanceSoFar * chance, Double::sum);
            return;
        }
        for (PathTree c : children.values()) c.sumUpChancesForPathsToEndState(chanceSoFar * chance, result);
    }

    int maxDepth() {
        if (terminal) return 0;
        int deepest = 0;
        for (PathTree c : children.values()) deepest = Math.max(deepest, c.maxDepth());
        return 1 + deepest;
    }

    int size() {
        int n = 1;
        for (PathTree c : children.values()) n += c.size();
        return n;
    }

    static String describe(StateSnapshot s) {
        return "state: " + s.name() + s.label().map(l -> " - (Label: " + l.replaceAll("\\s+", " ") + ")").orElse("");
    }

    static String describe(TransitionSnapshot t) {
        return t.name() + t.label().map(l -> " - (Label: " + l.replaceAll("\\s+", " ") + ")").orElse("");
    }
}
