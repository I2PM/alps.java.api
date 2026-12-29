package net.i2pm.alps.sisi;

import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.snapshot.SubjectBehaviorSnapshot;
import net.i2pm.alps.snapshot.ElementSnapshot;
import net.i2pm.alps.snapshot.MessageExchangeSnapshot;
import net.i2pm.alps.snapshot.StateSnapshot;
import net.i2pm.alps.snapshot.SubjectSnapshot;
import net.i2pm.alps.snapshot.TransitionSnapshot;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

import javax.xml.parsers.DocumentBuilderFactory;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * SiSi's view of one subject (or macro behavior): its path tree, the response, first-send and trigger paths it
 * offers to the others, its waiting time until it is activated, and its results. Port of {@code SiSi_Subject}.
 * Subjects and messages are matched by label, as in SiSi.
 */
class SubjectRun {

    static final String INTERFACE_RESPONSES = SimpleSimData.ALPS + "hasSimpleSimInterfaceSubjectResponseDefinition";

    final String name;
    final String iri;
    final SubjectSnapshot subject;
    final SubjectBehaviorSnapshot behavior;
    final SiSiSettings settings;
    final Simulation simulation;
    final boolean isInterface;

    PathTree root;
    boolean rootValid;
    /** The paths exceeded the limits (see {@link SiSiSettings#maxPathSteps()}): not simulated, and reported as such. */
    private boolean tooManyPaths;
    private StateSnapshot startState;
    /** Subjects extending this one (ALPS): answers not found here are looked up there. */
    final List<SubjectRun> extendingSubjects = new ArrayList<>();
    private final List<StateSnapshot> entryStateExtensions = new ArrayList<>();
    private final List<PathTree> additionalEntryPaths = new ArrayList<>();

    /** corresponding subject -> inquiry message -> response message -> response object */
    final Map<String, Map<String, Map<String, ResponseObject>>> responseObjects = new LinkedHashMap<>();
    /** receiving subject -> message -> first-send object */
    final Map<String, Map<String, ResponseObject>> firstSendPaths = new LinkedHashMap<>();
    /** corresponding subject -> inquiry message -> triggered subject -> message -> trigger object */
    final Map<String, Map<String, Map<String, Map<String, ResponseObject>>>> triggerPaths = new LinkedHashMap<>();

    Distribution waitingUntilActivation = new Distribution();
    Distribution waitingUntilActivationPrevious;
    double sumOfIncomingFirstSendChances = 1;
    double previousSumOfIncomingFirstSendChances;
    boolean usingTrigger;
    private final Map<String, Boolean> activatedByCache = new HashMap<>();
    boolean runtimeClear;
    private boolean responsesClear;
    private boolean firstSendsClear;
    private boolean triggersClear;

    final Set<String> messagesSentInSBD = new HashSet<>();
    final Set<String> messagesReceivedInSBD = new HashSet<>();
    final Set<String> statesInTree = new HashSet<>();
    private final Set<String> visitedTransitions = new HashSet<>();
    final Map<StateSnapshot, Double> endStateChances = new LinkedHashMap<>();

    Distribution activeDuration = new Distribution();
    Distribution inactiveDuration = new Distribution();
    Distribution billedDuration = new Distribution();
    CostDistribution costPerExecution = new CostDistribution();

    SubjectRun(String name, String iri, SubjectSnapshot subject, SubjectBehaviorSnapshot behavior, boolean isInterface,
               Simulation simulation) {
        this.name = name;
        this.iri = iri;
        this.subject = subject;
        this.behavior = behavior;
        this.isInterface = isInterface;
        this.settings = simulation.settings;
        this.simulation = simulation;
    }

    /** SiSi's name of a subject or message: its label (whitespace collapsed), else its ID. */
    static String nameOf(ElementSnapshot e) {
        if (e == null) return "";
        return e.label().orElse(e.name()).replaceAll("\\s+", " ").trim();
    }

    StateSnapshot startState() {
        return startState;
    }

    // ---------------------------------------------------------------- setting up (intializeSubject, intializeInterface)

    void initializeSubject() {
        if (behavior == null) {
            finding(Finding.Severity.WARNING, null, "Warning! No SBD page found for subject: " + name);
            return;
        }
        startState = findStartState();
        if (startState == null) {
            finding(Finding.Severity.WARNING, null, "Warning! No Start State found in SBD of: " + name);
            return;
        }
        try {
            buildPaths();
        } catch (Simulation.TooManyPathsException e) {
            tooManyPaths = true;
            root = null;
            rootValid = false;
            additionalEntryPaths.clear();
            responseObjects.clear();
            firstSendPaths.clear();
            triggerPaths.clear();
            finding(Finding.Severity.ERROR, null, "The behavior of " + name + " is not simulated: " + e.getMessage()
                    + ". Fewer choices in a row, or a smaller recursion depth, reduce the paths.");
            return;
        }
        compareMessagesSentInSIDAndSBD();
        tryToCalculateAllResponsePaths();
        tryToCalculateAllFirstSendPaths();
        tryToCalculateAllTriggerPaths(null);
    }

    private void buildPaths() {
        root = PathTree.newRoot(this, startState);
        rootValid = root.initialize();
        if (!rootValid) {
            finding(Finding.Severity.ERROR, null, "Could not find a route to an end state in SBD of: " + name);
            responsesClear = false;
            firstSendsClear = false;
            triggersClear = false;
            runtimeClear = false;
        }
        createAdditionalEntryPaths();
    }

    /**
     * The start state; an extension behavior without one is entered where a transition leaves a state reference
     * (a state of the extended behavior), else at a state reference that is reached at all.
     */
    private StateSnapshot findStartState() {
        StateSnapshot initial = behavior.initialState().orElse(null);
        if (initial != null) return initial;
        if (subject != null && subject.kind() == Subject.Kind.EXTENSION) {
            for (StateSnapshot s : behavior.states()) {
                if (s.kind() == State.Kind.REFERENCE && !s.outgoingTransitions().isEmpty()) entryStateExtensions.add(s);
            }
            if (!entryStateExtensions.isEmpty()) return entryStateExtensions.get(0);
        }
        for (StateSnapshot s : behavior.states()) {
            if (s.kind() == State.Kind.REFERENCE && !s.incomingTransitions().isEmpty()) return s;
        }
        return null;
    }

    /** Further entry points of an extension behavior, built only for the model check. */
    private void createAdditionalEntryPaths() {
        for (StateSnapshot entry : entryStateExtensions) {
            if (!entry.equals(startState)) {
                PathTree path = PathTree.newRoot(this, entry);
                path.checkOnly = true;
                path.initialize();
                additionalEntryPaths.add(path);
            }
            statesInTree.add(entry.iri());
        }
    }

    /** Interface subjects: no behavior; their answers come from the SimpleSim response definitions, if any. */
    void initializeInterface() {
        runtimeClear = true;
        responsesClear = true;
        firstSendsClear = true;
        triggersClear = true;
        if (subject == null) return;
        String xml = subject.value(INTERFACE_RESPONSES).orElse(null);
        if (xml == null || xml.isBlank()) return;
        Document doc;
        try {
            DocumentBuilderFactory f = DocumentBuilderFactory.newInstance();
            f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            doc = f.newDocumentBuilder().parse(new ByteArrayInputStream(xml.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            finding(Finding.Severity.WARNING, null, "Warning! Interface subject: " + name
                    + " - its response definition cannot be read: " + e.getMessage());
            return;
        }
        Element rootElement = doc.getDocumentElement();
        if (!"responseObjects".equals(rootElement.getLocalName() == null ? rootElement.getNodeName() : rootElement.getLocalName())) return;
        NodeList entries = rootElement.getChildNodes();
        for (int n = 0; n < entries.getLength(); n++) {
            if (!(entries.item(n) instanceof Element entry)) continue;
            List<String> values = new ArrayList<>();
            NodeList fields = entry.getChildNodes();
            for (int k = 0; k < fields.getLength(); k++) {
                if (fields.item(k).getNodeType() == Node.ELEMENT_NODE) values.add(fields.item(k).getTextContent().trim());
            }
            Double mean = values.size() >= 8 ? number(values.get(3)) : null;
            Double deviation = values.size() >= 8 ? number(values.get(4)) : null;
            Double chance = values.size() >= 8 ? number(values.get(7)) : null;
            if (mean == null || deviation == null || chance == null) {
                finding(Finding.Severity.WARNING, null, "Warning! Interface subject: " + name
                        + " - skipped incomplete or non-numeric response definition: " + String.join(", ", values));
                continue;
            }
            Distribution d = new Distribution();
            d.mean = Math.max(0, mean);
            d.standardDeviation = deviation;
            Double min = number(values.get(5));
            Double max = number(values.get(6));
            d.min = min == null ? d.mean : Math.min(min, d.mean);
            d.max = max == null ? d.mean : Math.max(max, d.mean);
            d.known = true;
            var byMessage = responseObjects.computeIfAbsent(values.get(0), k -> new LinkedHashMap<>())
                    .computeIfAbsent(values.get(1), k -> new LinkedHashMap<>());
            if (byMessage.containsKey(values.get(2))) {
                finding(Finding.Severity.WARNING, null, "Warning! Found Double Defintion for Response to: " + values.get(0)
                        + "'s message: " + values.get(1) + " with message: " + values.get(2));
                continue;
            }
            ResponseObject r = new ResponseObject(ResponseObject.Type.RESPONSE, simulation);
            r.chance = chance;
            r.averageDuration = d;
            r.correspondenceSubject = values.get(0);
            r.inquiryMessage = values.get(1);
            r.responseMessage = values.get(2);
            byMessage.put(values.get(2), r);
        }
    }

    private static Double number(String text) {
        try {
            return Double.parseDouble(text.replace(',', '.'));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private void compareMessagesSentInSIDAndSBD() {
        if (subject == null) return;
        Set<String> sentInSID = new LinkedHashSet<>();
        for (MessageExchangeSnapshot x : subject.outgoingMessageExchanges()) x.messageType().ifPresent(m -> sentInSID.add(nameOf(m)));
        Set<String> receivedInSID = new LinkedHashSet<>();
        for (MessageExchangeSnapshot x : subject.incomingMessageExchanges()) x.messageType().ifPresent(m -> receivedInSID.add(nameOf(m)));
        Set<String> sentInSBD = new HashSet<>(messagesSentInSBD);
        Set<String> receivedInSBD = new HashSet<>(messagesReceivedInSBD);
        collectMessages(behavior, sentInSBD, receivedInSBD, new HashSet<>());
        for (String m : sentInSID) {
            if (!sentInSBD.contains(m)) {
                finding(Finding.Severity.WARNING, null, "The message > " + m + " < is defined to be send in the SID but never send in SBD");
            }
        }
        for (String m : receivedInSID) {
            if (!receivedInSBD.contains(m)) {
                finding(Finding.Severity.WARNING, null, "The message > " + m + " < is defined to be received in the SID but never received in SBD");
            }
        }
    }

    /**
     * The messages sent and received in the behaviors of this subject except {@code simulated} (guards and macros, for
     * example) and in those of the subjects extending it, read from the model: they may not be simulated yet, or never.
     */
    private void collectMessages(SubjectBehaviorSnapshot simulated, Set<String> sent, Set<String> received, Set<SubjectRun> seen) {
        if (!seen.add(this)) return;
        for (SubjectBehaviorSnapshot b : subject.behaviors()) {
            if (b.equals(simulated)) continue;
            for (TransitionSnapshot t : b.transitions()) {
                if (t.isSend()) sent.add(nameOf(t.messageType().orElse(null)));
                if (t.isReceive()) received.add(nameOf(t.messageType().orElse(null)));
            }
        }
        for (SubjectRun e : extendingSubjects) e.collectMessages(null, sent, received, seen);
    }

    // ---------------------------------------------------------------- registering paths

    void addResponsePath(ResponsePath p) {
        var byMessage = responseObjects.computeIfAbsent(p.correspondenceSubject, k -> new LinkedHashMap<>())
                .computeIfAbsent(p.inquiryMessage, k -> new LinkedHashMap<>());
        ResponseObject r = byMessage.computeIfAbsent(p.responseMessage, k -> {
            ResponseObject o = new ResponseObject(ResponseObject.Type.RESPONSE, simulation);
            o.correspondenceSubject = p.correspondenceSubject;
            o.inquiryMessage = p.inquiryMessage;
            o.responseMessage = p.responseMessage;
            return o;
        });
        r.addPathIfNew(p);
    }

    void addFirstSendPath(ResponsePath p) {
        ResponseObject r = firstSendPaths.computeIfAbsent(p.triggeredSubject, k -> new LinkedHashMap<>())
                .computeIfAbsent(p.responseMessage, k -> {
                    ResponseObject o = new ResponseObject(ResponseObject.Type.FIRST_SEND, simulation);
                    o.targetSubject = p.triggeredSubject;
                    o.responseMessage = p.responseMessage;
                    return o;
                });
        r.addPathIfNew(p);
    }

    void addTriggerPath(ResponsePath p) {
        ResponseObject r = triggerPaths.computeIfAbsent(p.correspondenceSubject, k -> new LinkedHashMap<>())
                .computeIfAbsent(p.inquiryMessage, k -> new LinkedHashMap<>())
                .computeIfAbsent(p.triggeredSubject, k -> new LinkedHashMap<>())
                .computeIfAbsent(p.responseMessage, k -> {
                    ResponseObject o = new ResponseObject(ResponseObject.Type.TRIGGER, simulation);
                    o.correspondenceSubject = p.correspondenceSubject;
                    o.targetSubject = p.triggeredSubject;
                    o.inquiryMessage = p.inquiryMessage;
                    o.responseMessage = p.responseMessage;
                    return o;
                });
        r.addPathIfNew(p);
    }

    // ---------------------------------------------------------------- what this subject answers

    /** The paths on which this subject answers {@code inquiry} from {@code sender} with {@code response}. */
    ResponseObject responseObject(String sender, String inquiry, String response) {
        return responseObject(sender, inquiry, response, new HashSet<>());
    }

    /** @param asked the subjects asked already, as subjects can extend each other in a circle */
    private ResponseObject responseObject(String sender, String inquiry, String response, Set<SubjectRun> asked) {
        asked.add(this);
        ResponseObject found = null;
        var bySubject = responseObjects.get(sender);
        if (bySubject != null) {
            if (bySubject.get(inquiry) != null) found = bySubject.get(inquiry).get(response);
        } else {
            for (SubjectRun e : extendingSubjects) {
                if (asked.contains(e)) continue;
                found = e.responseObject(sender, inquiry, response, asked);
                if (found != null) break;
            }
        }
        if (found != null) found.refreshChanceFromPaths();
        if (found == null && isInterface) {
            ResponseObject r = new ResponseObject(ResponseObject.Type.RESPONSE, simulation);
            r.averageDuration = Distribution.known();  // SiSi's default response time of interfaces: 0
            r.chance = 1;
            r.inquiryMessage = inquiry;
            r.responseMessage = response;
            r.correspondenceSubject = sender;
            found = r;
        }
        return found;
    }

    /** The paths on which this subject sends {@code message} to {@code receiver} without being asked. */
    ResponseObject firstSendObject(String receiver, String message) {
        return firstSendObject(receiver, message, new HashSet<>());
    }

    /** @param asked the subjects asked already, as subjects can extend each other in a circle */
    private ResponseObject firstSendObject(String receiver, String message, Set<SubjectRun> asked) {
        asked.add(this);
        ResponseObject result = null;
        if (firstSendPaths.containsKey(receiver)) {
            result = firstSendPaths.get(receiver).get(message);
        } else if (isInterface) {
            result = new ResponseObject(ResponseObject.Type.FIRST_SEND, simulation);
            result.targetSubject = receiver;
            result.responseMessage = message;
        } else {
            for (SubjectRun e : extendingSubjects) {
                if (asked.contains(e)) continue;
                result = e.firstSendObject(receiver, message, asked);
                if (result != null) break;
            }
        }
        if (result != null) result.refreshChanceFromPaths();
        return result;
    }

    /**
     * Trigger paths: this subject sends {@code message} to {@code subjectAskingMe} after receiving something from
     * {@code originalTrigger} (directly, or through other subjects it receives from). Port of
     * {@code tryToFindATriggerSendObjectFrom}.
     */
    ResponseObject findTriggerSendObject(String originalTrigger, String subjectAskingMe, String message,
                                         List<SubjectRun> askedInPath) {
        if (askedInPath == null) {
            askedInPath = new ArrayList<>();
        } else {
            if (originalTrigger.equals(name)) return null;
            for (SubjectRun s : askedInPath) if (s.name.equals(name)) return null;
        }
        askedInPath.add(this);
        ResponseObject own = null;
        ResponseObject incoming = null;
        for (var bySubject : triggerPaths.entrySet()) {
            for (var byInquiry : bySubject.getValue().entrySet()) {
                var byTriggered = byInquiry.getValue().get(subjectAskingMe);
                if (byTriggered == null || !byTriggered.containsKey(message)) continue;
                ResponseObject trigger = byTriggered.get(message);
                if (bySubject.getKey().equals(originalTrigger)) {
                    if (own == null) own = summing();
                    trigger.tryToCalculateChanceAndTime();
                    own.integrateAsAlternative(trigger);
                } else {
                    SubjectRun other = simulation.subject(bySubject.getKey());
                    if (other == null) continue;
                    ResponseObject further = other.findTriggerSendObject(originalTrigger, name, byInquiry.getKey(),
                            new ArrayList<>(askedInPath));
                    if (further != null) {
                        further.setAllPathsToUnknownDuration();
                        further.tryToCalculateChanceAndTime();
                        if (own == null) own = summing();
                        trigger.tryToCalculateChanceAndTime();
                        own.integrateAsAlternative(trigger);
                        if (incoming == null) incoming = summing();
                        incoming.integrateAsAlternative(further);
                    }
                }
            }
        }
        ResponseObject result = own;
        if (incoming != null) {
            if (result == null) result = incoming;
            else result.integrateInSequence(incoming);
        }
        reportTriggerChanceAbove100(own, subjectAskingMe, message);
        reportTriggerChanceAbove100(incoming, subjectAskingMe, message);
        return result;
    }

    private ResponseObject summing() {
        ResponseObject r = new ResponseObject(ResponseObject.Type.TRIGGER, simulation);
        r.averageDuration.known = true;
        return r;
    }

    private void reportTriggerChanceAbove100(ResponseObject summing, String receiver, String message) {
        if (summing == null || summing.uncappedChanceSum <= 1.000001) return;
        finding(Finding.Severity.WARNING, null, String.format(java.util.Locale.ROOT, "Warning: the trigger paths in %s"
                + " that lead to the message > %s < to %s add up to %.1f%%. They are treated as alternatives and capped"
                + " at 100%% - check whether the paths really exclude each other and whether their chances are right.",
                name, message, receiver, summing.uncappedChanceSum * 100));
    }

    // ---------------------------------------------------------------- activation

    double sumOfIncomingFirstSendChancesWithoutInfluenceFrom(String subjectName, List<SubjectRun> checked) {
        if (subjectName.equals(name)) return 0;
        if (checked == null) {
            checked = new ArrayList<>();
        } else {
            for (SubjectRun s : checked) if (s.name.equals(name)) return 0;
        }
        checked.add(this);
        double result = 0;
        if (root != null && root.state != null) {
            if (root.state.kind() == net.i2pm.alps.api.State.Kind.RECEIVE) {
                for (PathTree c : root.children.values()) {
                    if (c.responseContextSubject.equals(subjectName)) continue;
                    SubjectRun correspondence = simulation.subject(c.responseContextSubject);
                    if (correspondence == null) continue;
                    ResponseObject firstSend = correspondence.firstSendObject(name, c.responseContextMessage);
                    if (firstSend != null) {
                        result += firstSend.chance
                                * correspondence.sumOfIncomingFirstSendChancesWithoutInfluenceFrom(subjectName, checked);
                    }
                }
            } else {
                result = 1;
            }
        }
        return result;
    }

    /** The chance that this subject is activated at all, seen from a subject waiting for it. */
    double activationChanceSeenFrom(String waitingSubject, List<SubjectRun> checked) {
        if (waitingSubject.equals(name) || root == null || root.state == null
                || root.state.kind() != net.i2pm.alps.api.State.Kind.RECEIVE) {
            return 1;
        }
        if (checked == null) {
            checked = new ArrayList<>();
        } else {
            for (SubjectRun s : checked) if (s.name.equals(name)) return 0;
        }
        checked.add(this);
        double result = 0;
        for (PathTree c : root.children.values()) {
            if (!c.isReceivePath()) continue;
            if (c.responseContextSubject.equals(waitingSubject)) {
                result += 1;
            } else {
                SubjectRun sender = simulation.subject(c.responseContextSubject);
                if (sender == null) continue;
                ResponseObject firstSend = sender.firstSendObject(name, c.responseContextMessage);
                if (firstSend != null) {
                    result += firstSend.chance * sender.activationChanceSeenFrom(waitingSubject, new ArrayList<>(checked));
                }
            }
        }
        return Math.min(1, result);
    }

    boolean isActivatedBy(String subjectName, List<SubjectRun> checked) {
        Boolean cached = activatedByCache.get(subjectName);
        if (cached != null) return cached;
        boolean result = false;
        if (root != null && root.state != null && root.state.kind() == net.i2pm.alps.api.State.Kind.RECEIVE) {
            boolean go = true;
            if (checked == null) {
                checked = new ArrayList<>();
            } else {
                for (SubjectRun s : checked) {
                    if (s.name.equals(name)) {
                        go = false;
                        break;
                    }
                }
            }
            if (go) {
                checked.add(this);
                for (PathTree c : root.children.values()) {
                    if (!c.isReceivePath()) continue;
                    if (c.responseContextSubject.equals(subjectName)) {
                        result = true;
                        activatedByCache.putIfAbsent(subjectName, true);
                        break;
                    }
                    if (c.inputReceiveCorrespondence != null && c.inputReceiveCorrespondence.isActivatedBy(subjectName, checked)) {
                        result = true;
                        activatedByCache.putIfAbsent(subjectName, true);
                        break;
                    }
                }
            }
        }
        activatedByCache.putIfAbsent(subjectName, false);
        return result;
    }

    // ---------------------------------------------------------------- calculating (tryToCalculate...)

    void tryToCalculateAllPaths() {
        if (root != null) root.tryToDetermineTreeDuration();
    }

    void tryToCalculateAllResponsePaths() {
        for (var bySubject : responseObjects.values()) {
            for (var byInquiry : bySubject.values()) {
                for (ResponseObject r : byInquiry.values()) r.tryToCalculateChanceAndTime();
            }
        }
    }

    void tryToCalculateAllFirstSendPaths() {
        for (var byReceiver : firstSendPaths.values()) {
            for (ResponseObject r : byReceiver.values()) {
                double previous = r.averageDuration.mean;
                r.tryToCalculateChanceAndTime();
                if (Double.compare(previous, r.averageDuration.mean) != 0) {
                    SubjectRun target = simulation.subject(r.targetSubject);
                    if (target != null && target != this) {
                        target.waitingUntilActivation.known = false;
                        target.tryToCalculateAllFirstSendPaths();
                    }
                }
            }
        }
    }

    void tryToCalculateAllTriggerPaths(List<String> triggeredSubjects) {
        if (triggeredSubjects != null && triggeredSubjects.contains(name)) return;
        for (var bySubject : triggerPaths.values()) {
            for (var byInquiry : bySubject.values()) {
                for (var byTriggered : byInquiry.values()) {
                    for (ResponseObject r : byTriggered.values()) {
                        double previous = r.averageDuration.mean;
                        r.tryToCalculateChanceAndTime();
                        if (Double.compare(previous, r.averageDuration.mean) != 0) {
                            SubjectRun target = simulation.subject(r.targetSubject);
                            if (target != null && target.usingTrigger) {
                                if (triggeredSubjects == null) triggeredSubjects = new ArrayList<>();
                                triggeredSubjects.add(name);
                                target.tryToCalculateAllTriggerPaths(triggeredSubjects);
                            }
                        }
                    }
                }
            }
        }
    }

    boolean activeDurationKnown() {
        if (runtimeClear) return true;
        if (root != null && rootValid) {
            runtimeClear = root.overall.known;
            return runtimeClear;
        }
        return false;
    }

    boolean allTriggerPathsKnown() {
        if (isInterface) triggersClear = true;
        if (triggersClear) return true;
        for (var bySubject : triggerPaths.values()) {
            for (var byInquiry : bySubject.values()) {
                for (var byTriggered : byInquiry.values()) {
                    for (ResponseObject r : byTriggered.values()) {
                        if (!r.averageDuration.known) {
                            triggersClear = false;
                            return false;
                        }
                    }
                }
            }
        }
        triggersClear = true;
        return true;
    }

    boolean allResponsePathsKnown() {
        if (isInterface) responsesClear = true;
        if (responsesClear) return true;
        for (var bySubject : responseObjects.values()) {
            for (var byInquiry : bySubject.values()) {
                for (ResponseObject r : byInquiry.values()) if (!r.averageDuration.known) return false;
            }
        }
        responsesClear = true;
        return true;
    }

    boolean allFirstSendPathsKnown() {
        if (firstSendsClear) return true;
        for (var byReceiver : firstSendPaths.values()) {
            for (ResponseObject r : byReceiver.values()) if (!r.averageDuration.known) return false;
        }
        return true;
    }

    // ---------------------------------------------------------------- results and the remaining checks

    void calculateActiveDuration() {
        if (root != null && rootValid) {
            activeDuration = root.getDurationIncludingSubtrees();
            inactiveDuration = root.overallWaiting;
            billedDuration = root.overallBilled;
            costPerExecution = root.overallCost;
            root.sumUpChancesForPathsToEndState(1, endStateChances);
            reportEndStateChances();
        }
    }

    private void reportEndStateChances() {
        double sum = 0;
        for (Map.Entry<StateSnapshot, Double> e : endStateChances.entrySet()) {
            sum += e.getValue();
            if (e.getValue() <= 0) {
                finding(Finding.Severity.WARNING, e.getKey(), "Warning: 0% chance to reach end state: "
                        + e.getKey().label().orElse(e.getKey().name()) + "(ID: " + e.getKey().name()
                        + "). -> Possible errors in process model!");
            }
        }
        if (sum < settings.warningLevelForPathChances()) {
            finding(Finding.Severity.NOTE, null, "Note: Sum of chances to reach an end states in subject " + name
                    + " is: " + sum + " . -> This could be an indicator for errors if the behavior is linear (should"
                    + " be close to 1,0) . However, if your behavior is cyclic, this is relatively normal.");
        }
    }

    /** Every state and transition should lie on a valid path; group states are containers and do not count. */
    void checkAllStatesAndTransitionsInAPath() {
        if (behavior == null || tooManyPaths) return;
        Set<String> inTree = new HashSet<>(visitedTransitions);
        inTree.addAll(statesInTree);
        for (PathTree p : additionalEntryPaths) collectStates(p, inTree);
        for (StateSnapshot s : behavior.states()) {
            if (s.kind() != net.i2pm.alps.api.State.Kind.GROUP && !inTree.contains(s.iri())) {
                finding(Finding.Severity.WARNING, s, "shape: " + PathTree.describe(s).substring("state: ".length())
                        + " not in a valid path ");
            }
        }
        for (TransitionSnapshot t : behavior.transitions()) {
            if (!inTree.contains(t.iri())) {
                finding(Finding.Severity.WARNING, t, "shape: " + PathTree.describe(t) + " not in a valid path ");
            }
        }
    }

    private static void collectStates(PathTree p, Set<String> into) {
        if (p.state != null && !p.children.isEmpty()) into.add(p.state.iri());
        for (PathTree c : p.children.values()) collectStates(c, into);
    }

    boolean firstVisit(ElementSnapshot transition) {
        return visitedTransitions.add(transition.iri());
    }

    void finding(Finding.Severity severity, ElementSnapshot element, String message) {
        simulation.report(severity, name, element == null ? iri : element.iri(), message);
    }

    SubjectRun macro(SubjectBehaviorSnapshot macroBehavior, StateSnapshot caller, int pathLength) {
        return simulation.macro(macroBehavior, this, caller, pathLength);
    }

    SubjectResult result() {
        Map<String, Double> chances = new LinkedHashMap<>();
        endStateChances.forEach((s, c) -> chances.put(s.name(), c));
        String category = subject == null ? "" : Simulation.categoryName(simulation.categoryKeyOf(subject));
        Map<String, String> vsm = new LinkedHashMap<>();
        if (subject != null) {
            subject.value(SimpleSimData.VSM_SUBJECT_TYPE).ifPresent(v -> vsm.put("subjectType", v));
            subject.value(SimpleSimData.VSM_QUALITY_RATE).ifPresent(v -> vsm.put("qualityRate", v));
            subject.value(SimpleSimData.VSM_PROCESS_QUANTITY).ifPresent(v -> vsm.put("processQuantity", v));
            subject.value(SimpleSimData.VSM_AVAILABILITY).ifPresent(v -> vsm.put("availability", v));
            subject.value(SimpleSimData.VSM_INVENTORY).ifPresent(v -> vsm.put("inventory", v));
        }
        if (root == null || !rootValid) {
            return new SubjectResult(name, iri, false, TimeStats.ZERO, TimeStats.ZERO, TimeStats.ZERO, TimeStats.ZERO,
                    CostStats.ZERO, TimeStats.ZERO, TimeStats.ZERO, TimeStats.ZERO, category, List.of(), vsm,
                    allResponsePathsKnown(), allFirstSendPathsKnown(), chances, 0, 0, 0);
        }
        double sum = chances.values().stream().mapToDouble(Double::doubleValue).sum();
        return new SubjectResult(name, iri, true, activeDuration.toStats(), inactiveDuration.toStats(),
                waitingUntilActivation.toStats(), billedDuration.toStats(), costPerExecution.toStats(),
                root.vsmMain.toStats(), root.vsmSecondary.toStats(), root.vsmWaiting.toStats(), category,
                Simulation.groupCategoryTimes(root.categoryDurations), vsm, allResponsePathsKnown(),
                allFirstSendPathsKnown(), chances, sum, root.size(), root.maxDepth());
    }

    static boolean isInterfaceKind(Subject.Kind kind) {
        return kind == Subject.Kind.INTERFACE || kind == Subject.Kind.GROUP;
    }
}
