package net.i2pm.alps.sisi;

import net.i2pm.alps.api.MessageSpecification;
import net.i2pm.alps.api.ModelLayer;
import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.State;
import net.i2pm.alps.api.Subject;
import net.i2pm.alps.api.SubjectBehavior;
import net.i2pm.alps.core.GraphDocument;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** VSM times, element category times, the value stream summary and the reports. */
class ValueStreamAndReportsTest {

    static final String DAY_TIME = "http://www.w3.org/2001/XMLSchema#dayTimeDuration";
    static final String NS = "http://example.org/sisi-vsm#";
    static final double EPS = 1e-6;

    PassDocument doc;
    PassProcessModel model;
    ModelLayer layer;
    Subject clerk;
    SubjectBehavior b;

    @BeforeEach
    void setUp() {
        doc = PassDocument.create("http://example.org/sisi-vsm");
        model = doc.createProcessModel("Model");
        layer = model.createLayer("Layer", ModelLayer.Kind.BASE);
        clerk = layer.createSubject("Clerk & Co");
        b = clerk.createBaseBehavior("SBD");
    }

    State state(String id, Duration mean, String vsmCategory) {
        State s = b.createState(id, State.Kind.DO);
        s.setValue(SimpleSimData.DURATION_MEAN, mean.toString(), DAY_TIME);
        if (vsmCategory != null) s.setValue(SimpleSimData.VSM_TIME_CATEGORY, vsmCategory);
        return s;
    }

    static double hours(Duration d) {
        return d.toNanos() / 3_600_000_000_000d;
    }

    /** Main 2 h, then secondary 1 h, then waiting 30 min (end). */
    void threeStates() {
        State main = state("Main", Duration.ofHours(2), "Main Processing Time");
        State secondary = state("Secondary", Duration.ofHours(1), "Secondary Processing Time");
        State waiting = state("Waiting", Duration.ofMinutes(30), "Waiting Time");
        waiting.setEndState(true);
        b.createTransition("T1", main, secondary);
        b.createTransition("T2", secondary, waiting);

        // an element category on the main state, as the exporter writes it: a class of the model with a label
        Model raw = ((GraphDocument) doc).rawModel();
        var category = raw.createResource(NS + "DoState_Category_c1");
        raw.add(category, RDFS.label, "Approval");
        raw.add(raw.getResource(main.iri()), RDF.type, category);
    }

    @Test
    void statesCountForTheirVsmTimeCategory() {
        threeStates();
        SubjectResult r = SiSi.run(model).subject("Clerk & Co").orElseThrow();
        assertEquals(2, hours(r.vsmMainProcessing().mean()), EPS);
        assertEquals(1, hours(r.vsmSecondaryProcessing().mean()), EPS);
        assertEquals(0.5, hours(r.vsmWaiting().mean()), EPS);
        assertEquals(3.5, hours(r.activeDuration().mean()), EPS);
    }

    @Test
    void elementCategoriesAreNamedByTheirLabel() {
        threeStates();
        SubjectResult r = SiSi.run(model).subject("Clerk & Co").orElseThrow();
        assertEquals(1, r.categoryTimes().size());
        CategoryTime approval = r.categoryTimes().get(0);
        assertEquals("Approval", approval.name());
        assertEquals(2, hours(approval.total().mean()), EPS);
        assertEquals(2, hours(approval.doStates().mean()), EPS);
        assertEquals(0, hours(approval.sendStates().mean()), EPS);

        // from a snapshot alone the category is named by its ID
        SubjectResult fromSnapshot = SiSi.run(model.snapshot(), SiSiSettings.defaults()).subject("Clerk & Co").orElseThrow();
        assertEquals("c1", fromSnapshot.categoryTimes().get(0).name());
    }

    @Test
    void theValueStreamSummaryAddsUpMessagesAndSubjects() {
        threeStates();
        MessageSpecification m1 = layer.createMessageSpecification("M1");
        MessageSpecification m2 = layer.createMessageSpecification("M2");
        m1.setValue(SimpleSimData.TRANSMISSION_MEAN, "PT1H", DAY_TIME);
        m1.setValue(SimpleSimData.VSM_MESSAGE_TYPE, "Conveyance Time (internal)");
        m2.setValue(SimpleSimData.TRANSMISSION_MEAN, "PT2H", DAY_TIME);
        m2.setValue(SimpleSimData.VSM_MESSAGE_TYPE, "Information Flow (external)");

        ValueStreamSummary v = SiSi.run(model).valueStream();
        assertEquals(3, hours(v.messageTransmission().mean()), EPS);
        assertEquals(1, hours(v.conveyanceInternal()), EPS);
        assertEquals(2, hours(v.informationFlowExternal()), EPS);
        assertEquals(0, hours(v.conveyanceExternal()), EPS);
        assertEquals(2, hours(v.mainProcessing().mean()), EPS);
        assertEquals(1, hours(v.secondaryProcessing().mean()), EPS);
        assertEquals(0.5, hours(v.waiting().mean()), EPS);
        assertEquals("Approval", v.processCategories().get(0).name());
    }

    @Test
    void reportsContainTheResults() {
        threeStates();
        SimulationResult result = SiSi.run(model);

        String csv = Reports.subjectsCsv(result);
        String[] lines = csv.split("\n");
        assertEquals(2, lines.length, csv);
        assertTrue(lines[0].startsWith("subject;simulated;activeKnown;"));
        assertTrue(lines[1].startsWith("Clerk & Co;true;true;"), lines[1]);
        assertTrue(lines[1].contains(";3.50;"), "the active mean in hours: " + lines[1]);
        assertTrue(Reports.endStatesCsv(result).contains("Clerk & Co;Waiting;1.0000"));

        String html = Reports.html(result, "Test <model>");
        assertTrue(html.startsWith("<!DOCTYPE html>"));
        assertTrue(html.contains("<title>Test &lt;model&gt;</title>"), "titles are escaped");
        assertTrue(html.contains("Clerk &amp; Co"), "names are escaped");
        assertTrue(html.contains("Value stream summary"));
        assertTrue(html.contains(">Approval<"));
        assertTrue(html.contains(">3.50<"));
    }
}
