package net.i2pm.alps.sisi;

import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.ValidationReport;
import net.i2pm.alps.snapshot.ProcessSnapshot;

import java.util.Optional;

/**
 * The model check: SiSi run with the settings of the Visio add-in's Model Check button (recursion depth 2), reporting
 * only its findings, sorted into the add-in's sections. Optionally the library's ontology validation runs first.
 * <pre>{@code
 * ModelCheckReport check = ModelCheck.run(model);                        // SiSi's findings, depth 2
 * check.constructionProblems();                                          // fix these first
 * check.findings(Finding.Section.RUNTIME_CHANCE);                        // one section, or check.findings() for all
 * ModelCheck.run(model, ModelCheckOptions.defaults().withValidation());  // validation (or its current result) + SiSi
 * doc.validate();                                                        // the ontology validation alone
 * System.out.println(check);                                             // text for people; check.toJson() for agents
 * }</pre>
 * The three checks build on each other: SiSi's results are only meaningful for a model without validation errors;
 * a validation made after the document's last change is reused (see {@link PassDocument#currentValidation()}).
 */
public final class ModelCheck {

    private ModelCheck() { }

    /** SiSi's model check with the defaults: depth 2, without the ontology validation. */
    public static ModelCheckReport run(PassProcessModel model) {
        return run(model, ModelCheckOptions.defaults());
    }

    public static ModelCheckReport run(PassProcessModel model, ModelCheckOptions options) {
        ValidationReport validation = null;
        boolean reused = false;
        if (options.validates()) {
            PassDocument doc = model.document();
            Optional<ValidationReport> current = doc.currentValidation();
            reused = current.isPresent();
            validation = current.orElseGet(doc::validate);
            SiSi.LOG.info("Model check of {}: validation {}: {} error(s), {} warning(s)", model.iri(),
                    reused ? "reused (the document has not changed since)" : "run", validation.errors().size(),
                    validation.warnings().size());
            if (!validation.conforms() && !options.simulatesDespiteValidationErrors()) {
                SiSi.LOG.info("Model check of {}: SiSi not run because of the validation errors", model.iri());
                return new ModelCheckReport(model.iri(), options.depth(), validation, reused, false, null);
            }
        }
        SimulationResult result = SiSi.run(model, settings(options));
        return new ModelCheckReport(model.iri(), options.depth(), validation, reused, true, result.findings());
    }

    /** The model check on a snapshot: SiSi only (a snapshot cannot be validated). */
    public static ModelCheckReport run(ProcessSnapshot model, ModelCheckOptions options) {
        if (options.validates()) {
            throw new IllegalArgumentException("A snapshot cannot be validated: check the process model instead");
        }
        SimulationResult result = SiSi.run(model, settings(options));
        return new ModelCheckReport(model.iri(), options.depth(), null, false, true, result.findings());
    }

    private static SiSiSettings settings(ModelCheckOptions options) {
        return SiSiSettings.modelCheck().withMaxRecursionDepth(options.depth());
    }
}
