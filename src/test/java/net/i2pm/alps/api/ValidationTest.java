package net.i2pm.alps.api;

import net.i2pm.alps.api.ValidationIssue.Severity;
import net.i2pm.alps.api.ValidationOptions.Check;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** Validation finds modelling mistakes, and can be configured, switched off and triggered on load and save. */
class ValidationTest {

    @TempDir
    Path tempDir;

    PassDocument doc;
    ModelLayer layer;
    Subject customer;
    Subject shop;
    MessageSpecification order;
    SubjectBehavior customerSbd;
    SubjectBehavior shopSbd;
    State sendOrder;
    State customerDone;
    State receiveOrder;
    State shopDone;

    /** Customer sends an order to the shop, the shop receives it; both are then done. A correct model. */
    @BeforeEach
    void build() {
        doc = PassDocument.create("http://example.org/alps-test/validation");
        PassProcessModel model = doc.createProcessModel("OrderProcess");
        layer = model.createLayer("BaseLayer", ModelLayer.Kind.BASE);
        layer.setPriority(1);
        customer = layer.createSubject("Customer");
        shop = layer.createSubject("Shop");
        customer.setStartSubject(true);
        order = layer.createMessageSpecification("Order");

        customerSbd = customer.createBaseBehavior("SBD_Customer");
        sendOrder = customerSbd.createState("SendOrder", State.Kind.SEND);
        customerDone = customerSbd.createState("CustomerDone", State.Kind.DO);
        customerDone.setEndState(true);
        customerSbd.createTransition("Sent", sendOrder, customerDone).setMessage(shop, order);

        shopSbd = shop.createBaseBehavior("SBD_Shop");
        receiveOrder = shopSbd.createState("ReceiveOrder", State.Kind.RECEIVE);
        shopDone = shopSbd.createState("ShopDone", State.Kind.DO);
        shopDone.setEndState(true);
        shopSbd.createTransition("Received", receiveOrder, shopDone).setMessage(customer, order);
    }

    static Set<String> rules(ValidationReport report) {
        return report.issues().stream().map(ValidationIssue::rule).collect(Collectors.toSet());
    }

    static List<ValidationIssue> problems(ValidationReport report) {
        return report.issues().stream().filter(i -> i.severity().atLeast(Severity.WARNING)).toList();
    }

    @Test
    void aCorrectModelHasNoErrorsOrWarnings() {
        ValidationReport report = doc.validate();
        assertTrue(problems(report).isEmpty(), report::toString);
        assertTrue(report.conforms());
    }

    @Test
    void theOrderProcessFixtureConforms() throws IOException {
        PassDocument fixture = PassDocument.load(LoadFixtureTest.fixtureCopy(tempDir));
        ValidationReport report = fixture.validate();
        assertTrue(report.conforms(), report::toString);
    }

    @Test
    void aSendWithoutMatchingReceiveIsReported() {
        shopSbd.transitions().get(0).delete();
        ValidationReport report = doc.validate();
        List<ValidationIssue> found = report.ofRule("send-without-receive");
        assertEquals(1, found.size(), report::toString);
        assertEquals(Severity.WARNING, found.get(0).severity());
        assertEquals(Check.INTERACTION, found.get(0).check());
        assertTrue(found.get(0).element(doc).orElseThrow() instanceof Transition);
        // The shop's receive state is now a dead end
        assertEquals(receiveOrder.iri(), report.ofRule("state-dead-end").get(0).elementIri());
    }

    @Test
    void unreachableStatesAndDeadEndsAreReported() {
        State lost = customerSbd.createState("Lost", State.Kind.DO);
        ValidationReport report = doc.validate();
        assertEquals(List.of(lost.iri()), report.ofRule("state-unreachable").stream()
                .map(ValidationIssue::elementIri).toList(), report::toString);
        assertEquals(List.of(lost.iri()), report.ofRule("state-dead-end").stream()
                .map(ValidationIssue::elementIri).toList());
        assertTrue(report.conforms(), "warnings only");
    }

    @Test
    void missingPartsAreReportedByTheShapes() {
        Transition t = customerSbd.createTransition("Loose", customerDone, sendOrder, Transition.Kind.SEND);
        t.setSource(null);
        ValidationReport report = doc.validate();
        Set<String> found = rules(report);
        assertTrue(found.contains("transition-source"), report::toString);
        assertTrue(found.contains("send-transition-condition"), report::toString);
        assertFalse(report.conforms());
        assertTrue(report.about(t).stream().allMatch(i -> i.elementIri().equals(t.iri())));
    }

    @Test
    void aSendStateThatIsAnEndStateIsAContradiction() {
        sendOrder.setEndState(true);
        ValidationReport report = doc.validate();
        List<ValidationIssue> found = report.ofRule("disjoint-types");
        assertEquals(1, found.size(), report::toString);
        assertEquals(Severity.ERROR, found.get(0).severity());
        assertTrue(found.get(0).message().contains("EndState") && found.get(0).message().contains("SendState"));
    }

    @Test
    void linksToElementsOfTheWrongKindAreReported() {
        Transition t = customerSbd.transitions().get(0);
        // A transition pointing at a message specification instead of a state
        org.apache.jena.rdf.model.Model raw = ((net.i2pm.alps.core.GraphDocument) doc).rawModel();
        raw.add(raw.getResource(t.iri()), raw.createProperty(StandardPassIris.HAS_TARGET_STATE),
                raw.getResource(order.iri()));
        ValidationReport report = doc.validate();
        assertTrue(rules(report).contains("link-target-kind"), report::toString);
        assertTrue(rules(report).contains("transition-target"), "two targets, one of them not a state");
    }

    @Test
    void optionsSelectChecksRulesAndSeverities() {
        sendOrder.setEndState(true);
        customerSbd.createState("Lost", State.Kind.DO);

        assertTrue(doc.validate(ValidationOptions.off()).issues().isEmpty());

        ValidationReport onlyBehavior = doc.validate(ValidationOptions.defaults().only(Check.BEHAVIOR));
        assertTrue(onlyBehavior.issues().stream().allMatch(i -> i.check() == Check.BEHAVIOR), onlyBehavior::toString);
        assertFalse(onlyBehavior.issues().isEmpty());

        ValidationReport withoutContradictions = doc.validate(ValidationOptions.defaults().without(Check.CONTRADICTIONS));
        assertFalse(rules(withoutContradictions).contains("disjoint-types"));

        ValidationReport disabled = doc.validate(ValidationOptions.defaults().disable("state-unreachable"));
        assertFalse(rules(disabled).contains("state-unreachable"));
        assertTrue(rules(disabled).contains("state-dead-end"));

        ValidationReport errorsOnly = doc.validate(ValidationOptions.defaults().minimumSeverity(Severity.ERROR));
        assertTrue(errorsOnly.issues().stream().allMatch(i -> i.severity() == Severity.ERROR));
        assertFalse(errorsOnly.issues().isEmpty());

        // The document's own options are used by validate()
        doc.setValidationOptions(ValidationOptions.off());
        assertTrue(doc.validate().issues().isEmpty());
    }

    @Test
    void validationNeverChangesTheModel() throws IOException {
        sendOrder.setEndState(true);
        Path before = tempDir.resolve("before.nt");
        Path after = tempDir.resolve("after.nt");
        doc.save(before, SaveOptions.defaults().linksAsStated());
        doc.validate();
        doc.save(after, SaveOptions.defaults().linksAsStated());
        assertEquals(Files.readAllLines(before).stream().sorted().toList(),
                Files.readAllLines(after).stream().sorted().toList());
    }

    @Test
    void validationCanRunOnLoad() throws IOException {
        customerSbd.createState("Lost", State.Kind.DO);
        Path file = tempDir.resolve("model.owl");
        doc.save(file);

        List<ValidationReport> reports = new ArrayList<>();
        PassDocument.load(file, LoadOptions.defaults());
        assertTrue(reports.isEmpty(), "off by default");

        PassDocument loaded = PassDocument.load(file, LoadOptions.defaults()
                .validation(ValidationOptions.defaults().validateOnLoad().onReport(reports::add)));
        assertEquals(1, reports.size());
        assertTrue(rules(reports.get(0)).contains("state-unreachable"), reports.get(0)::toString);
        assertTrue(loaded.validationOptions().validatesOnLoad(), "the document keeps the options");
    }

    @Test
    void validationCanRunOnSaveAndRefuseToSaveErrors() throws IOException {
        List<ValidationReport> reports = new ArrayList<>();
        doc.setValidationOptions(ValidationOptions.defaults().validateOnSave().onReport(reports::add));
        doc.save(tempDir.resolve("ok.owl"));
        assertEquals(1, reports.size());

        sendOrder.setEndState(true);
        doc.setValidationOptions(ValidationOptions.defaults().rejectSaveWithErrors().onReport(reports::add));
        Path refused = tempDir.resolve("refused.owl");
        IOException e = assertThrows(IOException.class, () -> doc.save(refused));
        assertTrue(e.getMessage().contains("disjoint-types"), e.getMessage());
        assertFalse(Files.exists(refused), "nothing is written when saving is refused");
        assertEquals(2, reports.size());

        // Warnings do not block saving
        sendOrder.setEndState(false);
        customerSbd.createState("Lost", State.Kind.DO);
        doc.save(refused);
        assertTrue(Files.exists(refused));
    }

    /** Property IRIs used by the tests. */
    @Test
    void anUnchangedDocumentReusesItsValidation() {
        assertTrue(doc.currentValidation().isEmpty(), "never validated");
        ValidationReport first = doc.validate();
        assertTrue(doc.currentValidation().isPresent());
        assertTrue(first == doc.validate(), "validating the unchanged document again gives the same report");
        assertTrue(first != doc.validate(ValidationOptions.defaults().without(Check.INTERACTION)), "other checks: validated anew");

        long revision = doc.revision();
        customer.setLabel("Kunde", "de");
        assertTrue(doc.revision() > revision, "a change through the API counts");
        assertTrue(doc.currentValidation().isEmpty(), "after a change the validation is no longer current");
        assertTrue(first != doc.validate());

        doc.validate();
        org.apache.jena.rdf.model.Model raw = ((net.i2pm.alps.core.GraphDocument) doc).rawModel();
        raw.add(raw.createResource("http://example.org/x"), raw.createProperty("http://example.org/p"), "direct");
        assertTrue(doc.currentValidation().isEmpty(), "a change made directly in the raw model counts too");
    }

    static final class StandardPassIris {
        static final String NS = "http://www.i2pm.net/standard-pass-ont#";
        static final String HAS_TARGET_STATE = NS + "hasTargetState";
    }
}
