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
 * {@code SiSi_PathTree}; the tree is unrolled, so a state on a loop occurs once per visit, up to the recursion
 * depth.
 * <p>
 * Not ported yet (step 3, communication between subjects): waiting times for messages come from the senders'
 * response, first-send and trigger paths. Until then a path after a receive transition has an unknown waiting
 * time of 0, and the receive transitions of a state share its chance equally.
 */
final class PathTree {

    final SubjectRun run;
    final PathTree parent;
    final StateSnapshot state;
    /** The transition from the parent's state to this state ({@code null} for the root). */
    final TransitionSnapshot input;

    double chance;
    /** The chance that the message of a receive path arrives (from the sender's paths; 1 until ported). */
    double originalReceiveChance = 1;
    double receiveTimeoutChance;
    double receiveUserCancelChance;

    final Map<String, PathTree> children = new LinkedHashMap<>();
    boolean terminal;
    boolean cutOffByRecursionDepth;
    boolean endState;

    Distribution internalDuration = new Distribution();
    Distribution resultingWaitingTime = new Distribution();
    Distribution internalWaitingTime = new Distribution();
    Distribution overall = new Distribution();
    Distribution overallWaiting = new Distribution();
    Distribution overallBilled = new Distribution();
    Distribution internalBilled = new Distribution();
    CostDistribution overallCost = new CostDistribution();
    double internalCost;
    MacroRun macro;

    private PathTree(SubjectRun run, PathTree parent, StateSnapshot state, TransitionSnapshot input, double chance) {
        this.run = run;
        this.parent = parent;
        this.state = state;
        this.input = input;
        this.chance = chance;
    }

    /** Builds the tree from a start state; {@code null} if no path leads to an end. */
    static PathTree root(SubjectRun run, StateSnapshot start) {
        PathTree root = new PathTree(run, null, start, null, 1);
        return root.initialize() ? root : null;
    }

    private static PathTree terminal(SubjectRun run, PathTree parent, double chance) {
        PathTree t = new PathTree(run, parent, null, null, chance);
        t.terminal = true;
        t.overall = Distribution.known();
        t.overallWaiting = Distribution.known();
        t.overallBilled = Distribution.known();
        t.overallCost = CostDistribution.of(0);
        t.resultingWaitingTime = Distribution.known();
        return t;
    }

    // ---------------------------------------------------------------- building (intialize, createFollowUpPaths)

    private boolean initialize() {
        if (occurrences(state) > run.settings.maxRecursionDepth()) {
            // visited too often on this branch without reaching an end: the branch ends here
            cutOffByRecursionDepth = true;
            endState = false;
            parseInternalDuration();
            return true;
        }
        endState = state.isEndState() || state.kind() == State.Kind.REFERENCE;
        boolean valid = createFollowUpPaths();
        parseInternalDuration();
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

        // first round: the chances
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
                            + " - Note: for useful simulation only one duration based time-out transition is possible");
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
        if (endState && !receiveState) {
            sumOfChildChances += endStayChance();
        }

        // second round: the child paths
        boolean equalSplitReported = false;
        Set<String> doTransitionLabels = new HashSet<>();
        Map<String, Set<String>> receivedFrom = new HashMap<>();
        for (TransitionSnapshot t : outgoing) {
            StateSnapshot target = t.target().orElse(null);
            if (target == null) {
                run.findingOnce(Finding.Severity.ERROR, t, "transition: " + describe(t) + " has no target state");
                continue;
            }
            if (target.kind() == State.Kind.CHOICE_SEGMENT || target.kind() == State.Kind.CHOICE_SEGMENT_PATH) {
                run.findingOnce(Finding.Severity.NOTE, target, describe(target)
                        + " - choice segments are not simulated yet: the state is treated as a normal state");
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
                // all choice chances are 0 (or negative): split equally instead of dividing by zero
                if (numberOfStandardChoicePaths > 0) newChance = (1d / numberOfStandardChoicePaths) * (1 - timeoutChance);
                if (!equalSplitReported) {
                    run.finding(Finding.Severity.WARNING, state, describe(state) + ". Warning! The choice chances of the"
                            + " outgoing transitions sum up to 0 or less. The chances are split equally.");
                    equalSplitReported = true;
                }
            }

            PathTree child = new PathTree(run, this, target, t, newChance);
            if (t.kind() == Transition.Kind.RECEIVE) {
                child.receiveTimeoutChance = timeoutChance;
                if (numberOfUserCancels > 0) {
                    if (sumOfUserCancels >= 0 && sumOfUserCancels <= 1) {
                        child.receiveUserCancelChance = sumOfUserCancels;
                    } else {
                        run.finding(Finding.Severity.WARNING, state, describe(state) + ". Warning! The User Cancel"
                                + " Transition Chances add up to more than 100% and cancel any chances of receive.");
                    }
                }
            }
            if (child.initialize()) children.put(t.iri(), child);

            if (run.firstVisit(t)) checkTransition(t, doTransitionLabels, receivedFrom);
        }

        // at least one terminating path for an end state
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
        return !children.isEmpty();
    }

    private double choiceChance(TransitionSnapshot t) {
        return SimpleSimData.chance(t, SimpleSimData.CHOICE_CHANCE).orElse(SimpleSimData.DEFAULT_CHOICE_CHANCE);
    }

    /** The chance to stay in an end state (1 if the model does not state one). */
    private double endStayChance() {
        return SimpleSimData.chance(state, SimpleSimData.END_STAY_CHANCE).orElse(1d);
    }

    /** The model check of one outgoing transition, done once per transition (as SiSi does). */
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
            if (t.message().isEmpty()) run.finding(Finding.Severity.ERROR, t, "transition: " + describe(t) + " - Missing send message");
        }
        if (k == Transition.Kind.RECEIVE) {
            if (t.partner().isEmpty()) run.finding(Finding.Severity.ERROR, t, "transition: " + describe(t) + " - Missing sending subject");
            if (t.message().isEmpty()) {
                run.finding(Finding.Severity.ERROR, t, "transition: " + describe(t) + " - Missing received message");
            } else if (t.partner().isPresent()) {
                String sender = t.partner().get().iri();
                if (!receivedFrom.computeIfAbsent(sender, s -> new HashSet<>()).add(t.message().get().iri())) {
                    run.finding(Finding.Severity.ERROR, state, "receivestate: " + describe(state) + " - two outgoing"
                            + " transitions with the same sender/message combination found ("
                            + t.partner().get().name() + "/" + t.message().get().name() + ")");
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

    // ---------------------------------------------------------------- times of the state itself

    private void parseInternalDuration() {
        internalDuration = SimpleSimData.stateDuration(state, run.settings.sigmasForMinMax());
        internalCost = SimpleSimData.costPerExecution(state);
        StateSnapshot s = state;
        if (s.macroBehavior().isPresent()) {
            macro = run.macro(s.macroBehavior().get(), s);
            if (macro != null && macro.root != null) {
                internalDuration.add(macro.root.overall);
                internalDuration.known = macro.root.overall.known;
            }
        } else if (s.kind() == State.Kind.MACRO) {
            run.findingOnce(Finding.Severity.NOTE, s, "Note: No corresponding Macro Behavior could be found in this"
                    + " model for call in state: " + describe(s));
        }
    }

    /**
     * Chance that a state's duration exceeds the timeout of its duration time-out transition (normal
     * distribution; without a deviation it is derived from the max). Port of
     * {@code computeTimeOutChanceForFunctionState}.
     */
    private double timeoutChanceForFunctionState(TransitionSnapshot timeout) {
        Distribution d = SimpleSimData.stateDuration(state, run.settings.sigmasForMinMax());
        double timeoutTime = SimpleSimData.timeout(timeout);
        if (d.max < timeoutTime) {
            if (d.mean > 0) {
                run.finding(Finding.Severity.WARNING, state, "Warning! State: " + describe(state)
                        + ". With current Settings Max time Value < timeOutValue! time-out branch will not be counted");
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

    /** P(duration > time) for a normal distribution, bounded by min and max ({@code chanceOfExceeding}). */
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

    // ---------------------------------------------------------------- chances of receive paths (tryTodeterminTreeDuration)

    /** Recomputes the chances of receive paths, their timeouts and end-state stays, for the whole tree. */
    void normalizeReceiveChances() {
        for (PathTree c : children.values()) if (!c.terminal) c.normalizeReceiveChances();

        double sumOfReceiveChances = 0;
        double receiveTimeoutChanceHere = 0;
        double receiveUserCancelChanceHere = 0;
        boolean hasReceiveChild = false;
        PathTree terminalChild = null;
        PathTree timeoutChild = null;
        for (PathTree c : children.values()) {
            if (c.isReceivePath()) {
                sumOfReceiveChances += c.originalReceiveChance;
                receiveTimeoutChanceHere = c.receiveTimeoutChance;
                receiveUserCancelChanceHere = c.receiveUserCancelChance;
                hasReceiveChild = true;
            }
            if (c.terminal) terminalChild = c;
            if (timeoutChild == null && c.input != null && SimpleSimData.isDurationTimeout(c.input)) timeoutChild = c;
        }
        boolean useReceiveTimeout = hasReceiveChild && timeoutChild != null && parent != null;
        double receiveTimeoutTime = 0;
        if (useReceiveTimeout) {
            receiveTimeoutChanceHere = 0;  // replaced by comparing each message with the timeout time below
            receiveTimeoutTime = SimpleSimData.timeout(timeoutChild.input);
        }
        double remaining = (1 - receiveTimeoutChanceHere) - receiveUserCancelChanceHere;
        if (remaining < 0) {
            remaining = 0;
            run.finding(Finding.Severity.WARNING, state, "Warning: timeout and user cancel chances of state "
                    + describe(state) + " add up to more than 100%");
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
                run.finding(Finding.Severity.WARNING, state, "Warning: 0% chance for receiving after state: " + describe(state));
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
    }

    boolean isReceivePath() {
        return input != null && input.kind() == Transition.Kind.RECEIVE;
    }

    // ---------------------------------------------------------------- waiting time of this path

    /**
     * The waiting time before this path's state: after a receive transition the time until the message arrives
     * (from the communication analysis; unknown until it is ported), after the duration timeout of a receive
     * state the timeout itself, else none.
     */
    void determineResultingWaitingTime(ResponseTimes responses) {
        for (PathTree c : children.values()) if (!c.terminal) c.determineResultingWaitingTime(responses);
        if (isReceivePath()) {
            resultingWaitingTime = responses.waitingTimeFor(this);
        } else if (isTimeoutPathOfReceiveState()) {
            resultingWaitingTime = Distribution.exactly(SimpleSimData.timeout(input));
        } else {
            resultingWaitingTime = Distribution.known();
        }
    }

    private boolean isTimeoutPathOfReceiveState() {
        return parent != null && parent.parent != null && parent.state.kind() == State.Kind.RECEIVE
                && SimpleSimData.isDurationTimeout(input);
    }

    // ---------------------------------------------------------------- times including the subtrees (getDurationIncludingSubtrees)

    void computeDurations() {
        if (terminal) return;
        boolean absolute = run.settings.useAbsoluteMinMax();
        boolean countsWaiting = parent != null && parent.parent != null;

        overall = Distribution.known();
        overallWaiting = Distribution.known();
        overallBilled = Distribution.known();
        internalBilled = Distribution.known();

        overall.add(internalDuration);
        if (parent != null) {
            if (countsWaiting) {
                overall.add(resultingWaitingTime);
                overallWaiting.add(resultingWaitingTime);
            }
            overall.known = overall.known && resultingWaitingTime.known;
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
            }
            overallBilled.addWeighted(internalDuration, weight);
            internalBilled.addWeighted(internalDuration, weight);
        }

        overallCost = CostDistribution.of(internalCost);
        if (macroHasRoot) overallCost.add(macro.root.overallCost);
        double internalMinCost = overallCost.min;
        double internalMaxCost = overallCost.max;

        if (!children.isEmpty()) {
            double minMin = 0, maxMax = 0, minMinWait = 0, maxMaxWait = 0, minMinBilled = 0, maxMaxBilled = 0;
            double minMinCost = 0, maxMaxCost = 0;
            boolean first = true;
            overall.beginAlternatives();
            overallWaiting.beginAlternatives();
            overallBilled.beginAlternatives();
            overallCost.beginAlternatives();
            for (PathTree c : children.values()) {
                c.computeDurations();
                overall.addAlternative(c.overall, c.chance);
                overallWaiting.addAlternative(c.overallWaiting, c.chance);
                overallBilled.addAlternative(c.overallBilled, c.chance);
                overallCost.addAlternative(c.overallCost, c.chance);
                if (absolute) {
                    if (first) {
                        minMin = c.overall.min; maxMax = c.overall.max;
                        minMinWait = c.overallWaiting.min; maxMaxWait = c.overallWaiting.max;
                        minMinBilled = c.overallBilled.min; maxMaxBilled = c.overallBilled.max;
                        minMinCost = c.overallCost.min; maxMaxCost = c.overallCost.max;
                        first = false;
                    } else {
                        minMin = Math.min(minMin, c.overall.min); maxMax = Math.max(maxMax, c.overall.max);
                        minMinWait = Math.min(minMinWait, c.overallWaiting.min); maxMaxWait = Math.max(maxMaxWait, c.overallWaiting.max);
                        minMinBilled = Math.min(minMinBilled, c.overallBilled.min); maxMaxBilled = Math.max(maxMaxBilled, c.overallBilled.max);
                        minMinCost = Math.min(minMinCost, c.overallCost.min); maxMaxCost = Math.max(maxMaxCost, c.overallCost.max);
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
                overallCost.min = minMinCost + internalMinCost;
                overallCost.max = maxMaxCost + internalMaxCost;
            }
        } else if (absolute) {
            // as in SiSi: without child paths the absolute min/max are those of the state alone
            if (countsWaiting) {
                overall.min = internalDuration.min + resultingWaitingTime.min;
                overall.max = internalDuration.max + resultingWaitingTime.max;
                overallWaiting.min = resultingWaitingTime.min;
                overallWaiting.max = resultingWaitingTime.max;
            } else {
                overall.min = internalDuration.min;
                overall.max = internalDuration.max;
                overallWaiting.min = 0;
                overallWaiting.max = 0;
            }
            overallBilled.min = internalBilled.min;
            overallBilled.max = internalBilled.max;
            overallCost.min = internalMinCost;
            overallCost.max = internalMaxCost;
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

    /** Where the waiting times of receive paths come from: the communication analysis (step 3). */
    interface ResponseTimes {
        Distribution waitingTimeFor(PathTree receivePath);

        /** Until communication is ported: unknown waiting times of 0. */
        ResponseTimes UNKNOWN = path -> new Distribution();
    }
}
