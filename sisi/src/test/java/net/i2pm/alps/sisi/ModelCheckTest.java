package net.i2pm.alps.sisi;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.State;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The model check: SiSi with the Model Check button's settings, findings by section, optional validation. */
class ModelCheckTest {

    static PassDocument example5() throws Exception {
        return PassDocument.load(Path.of(ModelCheckTest.class.getResource("Example5.owl").toURI()));
    }

    @Test
    void findingsAreSortedIntoTheSectionsOfTheAddIn() throws Exception {
        PassProcessModel model = example5().processModels().get(0);
        ModelCheckReport check = ModelCheck.run(model);
        assertEquals(2, check.depth());
        assertTrue(check.simulated());
        assertTrue(check.validation().isEmpty());
        // Example5: two SID messages the behavior never uses (construction), a response that never comes
        // (additional), the end-state chances adding up to 87.5% (runtime chance)
        assertEquals(3, check.constructionProblems().size(), check.toString());
        assertEquals(1, check.additionalProblems().size(), check.toString());
        assertEquals(1, check.runtimeChanceProblems().size(), check.toString());
        assertEquals(check.findings().size(), check.constructionProblems().size() + check.additionalProblems().size()
                + check.runtimeChanceProblems().size());
        assertTrue(check.advice().startsWith("Fix the construction problems first"));
        assertFalse(check.isClean());
        String text = check.toString();
        assertTrue(text.contains("#### Construction Problems (3)") && text.contains("Advice: "), text);
    }

    @Test
    void theJsonIsValidAndCarriesCountsAndFindings() throws Exception {
        ModelCheckReport check = ModelCheck.run(example5().processModels().get(0));
        JsonObject json = JsonParser.parseString(check.toJson()).getAsJsonObject();
        assertEquals(2, json.get("depth").getAsInt());
        assertTrue(json.get("validation").isJsonNull());
        assertEquals(3, json.getAsJsonObject("counts").get("construction").getAsInt());
        assertEquals(check.findings().size(), json.getAsJsonArray("findings").size());
        assertEquals("CONSTRUCTION", json.getAsJsonArray("findings").get(0).getAsJsonObject().get("section").getAsString());
        assertEquals("\"a\\\"b\\\\c\\n\\u0001\"", Json.string("a\"b\\c\n\u0001"));
    }

    @Test
    void withValidationAnUnchangedDocumentIsNotValidatedTwice() throws Exception {
        PassDocument doc = example5();
        PassProcessModel model = doc.processModels().get(0);
        ModelCheckOptions options = ModelCheckOptions.defaults().withValidation();
        ModelCheckReport first = ModelCheck.run(model, options);
        assertTrue(first.validation().isPresent());
        assertFalse(first.validationReused());
        ModelCheckReport second = ModelCheck.run(model, options);
        assertTrue(second.validationReused(), "the document has not changed");
        assertTrue(first.validation().get() == second.validation().get());
        model.setLabel("changed", "");
        assertFalse(ModelCheck.run(model, options).validationReused(), "changed documents are validated again");
        JsonObject json = JsonParser.parseString(second.toJson()).getAsJsonObject();
        assertTrue(json.getAsJsonObject("validation").get("reused").getAsBoolean());
    }

    @Test
    void validationErrorsStopSiSiUnlessAskedOtherwise() throws Exception {
        PassDocument doc = example5();
        PassProcessModel model = doc.processModels().get(0);
        // a send state that is also an end state: types the ontology declares disjoint, a validation error
        var behavior = model.layers().get(0).subjects().get(0).baseBehavior().orElseThrow();
        behavior.createState("SendAndEnd", State.Kind.SEND).setEndState(true);
        ModelCheckReport stopped = ModelCheck.run(model, ModelCheckOptions.defaults().withValidation());
        assertFalse(stopped.validation().orElseThrow().conforms(), stopped.toString());
        assertFalse(stopped.simulated());
        assertFalse(stopped.validationReused(), "the changed document was validated anew");
        assertTrue(stopped.findings().isEmpty());
        assertTrue(stopped.advice().contains("SiSi did not run"));
        ModelCheckReport forced = ModelCheck.run(model,
                ModelCheckOptions.defaults().withValidation().simulatingDespiteValidationErrors());
        assertTrue(forced.simulated());
        assertTrue(forced.validationReused());
        assertTrue(forced.advice().startsWith("The ontology validation found"));
    }

    @Test
    void depthIsOneToFive() {
        assertThrows(IllegalArgumentException.class, () -> ModelCheckOptions.defaults().withDepth(0));
        assertThrows(IllegalArgumentException.class, () -> ModelCheckOptions.defaults().withDepth(6));
        assertEquals(5, ModelCheckOptions.defaults().withDepth(5).depth());
    }
}
