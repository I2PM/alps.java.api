package net.i2pm.alps.core;

import com.apicatalog.jsonld.JsonLdOptions;
import net.i2pm.alps.api.LoadIssue;
import net.i2pm.alps.api.LoadOptions;
import net.i2pm.alps.api.PassDocument;
import net.i2pm.alps.api.PassMerge;
import net.i2pm.alps.api.ModelLocation;
import net.i2pm.alps.api.PassElement;
import net.i2pm.alps.api.PassProcessModel;
import net.i2pm.alps.api.RdfFormat;
import net.i2pm.alps.api.SaveOptions;
import net.i2pm.alps.api.ValidationOptions;
import net.i2pm.alps.api.ValidationReport;
import net.i2pm.alps.core.vocab.Alps;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.graph.Graph;
import org.apache.jena.graph.GraphEvents;
import org.apache.jena.graph.GraphMemFactory;
import org.apache.jena.graph.Triple;
import org.apache.jena.graph.compose.Union;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Property;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFDataMgr;
import org.apache.jena.riot.RDFFormat;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.lang.LangJSONLD11;
import org.apache.jena.sys.JenaSystem;
import org.apache.jena.vocabulary.OWL2;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.RDFS;
import org.apache.jena.vocabulary.XSD;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * A PASS document backed by an in-memory Jena graph.
 * <p>
 * {@link #rawModel()} holds exactly the statements of the document; {@link #model()} adds inferences over the
 * bundled ontologies (class and property hierarchies, and inverse properties: see {@link PassInference}). Views
 * read through {@code model()} and write through it into the raw data.
 */
public final class GraphDocument implements PassDocument {

    static {
        Durations.register(); // xsd:duration values Jena would throw on are decided instead (see Durations)
    }

    // Jena must initialize itself before any of its classes is used in a static initializer;
    // otherwise its datatype registry can end up half-initialized.
    static {
        JenaSystem.init();
    }


    private static final Logger LOG = LoggerFactory.getLogger(GraphDocument.class);

    /** How many invalid IRIs a strict-mode error message lists before abbreviating. */
    private static final int MAX_LISTED_ISSUES = 20;

    private final Model raw;
    /** The document's statements plus the deductions; reads see both, writes go to the document's statements. */
    private final Model inferred;
    /** What the document's statements entail, kept up to date edit by edit (see {@link Inference}). */
    private final Graph deductions = GraphMemFactory.createDefaultGraph();
    private Inference.Hierarchy hierarchy;
    private final String baseIri;
    private final TypeRegistry registry;
    private final List<LoadIssue> loadIssues;
    private ValidationOptions validationOptions = ValidationOptions.defaults();
    private final Map<Resource, GraphElement> views = new HashMap<>();
    /** Counts the changes of the raw statements; see {@link #revision()}. */
    private long revision;
    /** The last validation, the revision it was made at and its options, for {@link #currentValidation()}. */
    private ValidationReport lastValidation;
    private long lastValidationRevision = -1;
    private ValidationOptions lastValidationOptions;

    private GraphDocument(Model raw, String baseIri, TypeRegistry registry, List<LoadIssue> loadIssues) {
        this.raw = raw;
        this.inferred = ModelFactory.createModelForGraph(new DocumentGraph(raw.getGraph(), deductions));
        recompute();
        // every change of the raw statements counts and keeps the deductions up to date, also changes made directly
        // through rawModel()
        raw.register(new org.apache.jena.rdf.listeners.StatementListener() {
            @Override
            public void addedStatement(Statement s) {
                revision++;
                added(s.asTriple());
            }

            @Override
            public void removedStatement(Statement s) {
                revision++;
                removed(s.asTriple());
            }

            @Override
            public void notifyEvent(Model m, Object event) {
                // bulk changes such as removeAll(...) are reported as one event, not statement by statement
                if (event instanceof GraphEvents) {
                    revision++;
                    recompute();
                }
            }
        });
        this.baseIri = baseIri;
        this.registry = registry;
        this.loadIssues = List.copyOf(loadIssues);
    }

    // ---------------------------------------------------------------- creating and loading

    public static GraphDocument load(Path file, LoadOptions options) throws IOException {
        return load(file, options, TypeRegistry.standard());
    }

    static GraphDocument load(Path file, LoadOptions options, TypeRegistry registry) throws IOException {
        byte[] content = Files.readAllBytes(file);
        RdfFormat format = FormatDetection.detect(file, content).orElseThrow(() ->
                new IOException("Cannot tell the RDF format of " + file
                        + " (expected RDF/XML or JSON-LD content, or a .ttl or .nt file)"));
        // Path.toUri() percent-encodes spaces and other characters that are not allowed in IRIs.
        return load(new ByteArrayInputStream(content), format, file.toAbsolutePath().toUri().toString(), options,
                registry, file.toString());
    }

    public static GraphDocument load(InputStream in, RdfFormat format, String baseIri, LoadOptions options)
            throws IOException {
        return load(in, format, baseIri, options, TypeRegistry.standard(), baseIri);
    }

    static GraphDocument load(InputStream in, RdfFormat format, String baseIri, LoadOptions options,
                                     TypeRegistry registry) throws IOException {
        return load(in, format, baseIri, options, registry, baseIri);
    }

    private static GraphDocument load(InputStream in, RdfFormat format, String baseIri, LoadOptions options,
                                      TypeRegistry registry, String sourceName) throws IOException {
        return load(in, format, baseIri, options, registry, sourceName, true);
    }

    private static GraphDocument load(InputStream in, RdfFormat format, String baseIri, LoadOptions options,
                                      TypeRegistry registry, String sourceName, boolean logged) throws IOException {
        Model model = ModelFactory.createDefaultModel();
        List<LoadIssue> issues = List.of();
        String text = IriRepair.decode(in.readAllBytes());
        LiteralCheck.ParserMessages messages = new LiteralCheck.ParserMessages(sourceName);
        try {
            String toParse = text;
            if (format == RdfFormat.JSON_LD) DocumentLimits.checkJsonNesting(text);
            else if (format != RdfFormat.RDF_XML) DocumentLimits.checkTurtleNesting(text);
            if (format == RdfFormat.RDF_XML || format == RdfFormat.JSON_LD) {
                // The formats PASS tools write; check (and repair) invalid IRIs before Jena sees them.
                boolean repair = options.iriHandling() == LoadOptions.IriHandling.REPAIR;
                IriRepair.Result scan = format == RdfFormat.RDF_XML
                        ? IriRepair.scanRdfXml(text, repair)
                        : JsonLdIriRepair.scan(text, repair);
                issues = scan.issues();
                if (!repair && !issues.isEmpty()) {
                    throw new IOException(strictModeMessage(sourceName, issues));
                }
                toParse = scan.text();
            }
            if (format == RdfFormat.RDF_XML) {
                toParse = DocumentLimits.expandEntities(toParse);
                DocumentLimits.checkXmlNesting(toParse);
            }
            var parser = RDFParser.fromString(toParse, lang(format)).base(baseIri).errorHandler(messages);
            if (format == RdfFormat.JSON_LD && !options.loadsRemoteContexts()) {
                parser.set(LangJSONLD11.JSONLD_OPTIONS, new JsonLdOptions((address, loaderOptions) -> {
                    throw new RiotException("it refers to the external context <" + address
                            + ">, which is only loaded with LoadOptions.allowRemoteContexts()");
                }));
            }
            parser.parse(model);
        } catch (RiotException e) {
            throw new IOException("Not a readable " + format + " document: " + e.getMessage(), e);
        }
        // Invalid literals never stop loading (not even in strict mode): they are kept unchanged and reported.
        List<LoadIssue> all = new ArrayList<>(issues);
        all.addAll(LiteralCheck.check(model, messages, text));
        if (!all.isEmpty()) {
            all.forEach(options.issueListener());
            if (logged) LOG.warn("Loaded {} with {} issue(s): {}; first: {}", sourceName, all.size(), countByKind(all),
                    all.get(0).message());
        }
        GraphDocument doc = new GraphDocument(model, declaredOntologyIri(model).orElse(baseIri), registry, all);
        doc.validationOptions = options.validation();
        doc.strictIris = options.iriHandling() == LoadOptions.IriHandling.STRICT;
        doc.remoteContexts = options.loadsRemoteContexts();
        if (options.validation().validatesOnLoad() && options.validation().isEnabled()) {
            options.validation().reportListener().accept(doc.validate());
        }
        return doc;
    }

    private static String countByKind(List<LoadIssue> issues) {
        Map<LoadIssue.Kind, Long> counts = new java.util.EnumMap<>(LoadIssue.Kind.class);
        issues.forEach(i -> counts.merge(i.kind(), 1L, Long::sum));
        return counts.entrySet().stream().map(e -> e.getValue() + " " + e.getKey())
                .collect(java.util.stream.Collectors.joining(", "));
    }

    private static String strictModeMessage(String sourceName, List<LoadIssue> issues) {
        StringBuilder sb = new StringBuilder("Invalid IRIs in " + sourceName + " (strict loading; use IriHandling.REPAIR"
                + " to percent-encode them):");
        issues.stream().limit(MAX_LISTED_ISSUES).forEach(i -> sb.append("\n  ").append(i.message()));
        if (issues.size() > MAX_LISTED_ISSUES) sb.append("\n  ... and ").append(issues.size() - MAX_LISTED_ISSUES).append(" more");
        return sb.toString();
    }

    public static GraphDocument create(String baseIri) {
        return create(baseIri, TypeRegistry.standard());
    }

    static GraphDocument create(String baseIri, TypeRegistry registry) {
        Model model = ModelFactory.createDefaultModel();
        String ns = namespaceOf(baseIri);
        model.setNsPrefix("", ns);
        model.setNsPrefix("pass", StandardPass.NS);
        model.setNsPrefix("alps", Alps.NS);
        model.setNsPrefix("owl", OWL2.NS);
        model.setNsPrefix("rdfs", RDFS.uri);
        model.setNsPrefix("xsd", XSD.NS);
        Resource ontology = model.createResource(stripHash(baseIri), OWL2.Ontology);
        ontology.addProperty(OWL2.imports, model.createResource(Ontologies.STANDARD_PASS_IRI));
        ontology.addProperty(OWL2.imports, model.createResource(Ontologies.ALPS_IRI));
        return new GraphDocument(model, stripHash(baseIri), registry, List.of());
    }

    // ---------------------------------------------------------------- PassDocument

    @Override
    public String baseIri() {
        return baseIri;
    }

    @Override
    public List<LoadIssue> loadIssues() {
        return loadIssues;
    }

    @Override
    public List<PassProcessModel> processModels() {
        return elements(PassProcessModel.class);
    }

    @Override
    public <T extends PassElement> List<T> elements(Class<T> kind) {
        List<T> result = new ArrayList<>();
        // Only elements described in this document, not individuals that live in the ontologies.
        for (Resource r : inferred.listSubjectsWithProperty(RDF.type, StandardPass.PASSProcessModelElement).toList()) {
            if (!raw.contains(r, null, (RDFNode) null)) continue;
            GraphElement view = view(r);
            if (kind.isInstance(view)) result.add(kind.cast(view));
        }
        result.sort(java.util.Comparator.comparing(PassElement::iri));
        return List.copyOf(result);
    }

    @Override
    public Optional<PassElement> element(String iri) {
        Resource r = inferred.getResource(iri);
        if (!inferred.contains(r, RDF.type, StandardPass.PASSProcessModelElement)) return Optional.empty();
        return Optional.of(view(r));
    }

    @Override
    public Optional<PassElement> elementById(String id) {
        return elementById(id, PassElement.class);
    }

    @Override
    public <T extends PassElement> Optional<T> elementById(String id, Class<T> kind) {
        // With several matches (IDs are only unique by convention) the one with the smallest IRI, so the result
        // does not depend on the order of the statements.
        T found = null;
        for (Statement s : raw.listStatements(null, StandardPass.hasModelComponentID, (RDFNode) null).toList()) {
            if (!s.getObject().isLiteral() || !id.equals(s.getObject().asLiteral().getLexicalForm())) continue;
            GraphElement view = view(s.getSubject());
            if (kind.isInstance(view) && (found == null || view.iri().compareTo(found.iri()) < 0)) {
                found = kind.cast(view);
            }
        }
        return Optional.ofNullable(found);
    }

    @Override
    public Optional<String> labelOf(String iri) {
        Resource r = raw.getResource(iri);
        for (Property p : List.of(RDFS.label, StandardPass.hasModelComponentLabel)) {
            for (RDFNode n : raw.listObjectsOfProperty(r, p).toList()) {
                if (n.isLiteral()) return Optional.of(n.asLiteral().getLexicalForm());
            }
        }
        return Optional.empty();
    }

    @Override
    public PassProcessModel createProcessModel(String id) {
        return (PassProcessModel) createElement(id, StandardPass.PASSProcessModel);
    }

    @Override
    public void save(Path file, SaveOptions options) throws IOException {
        RdfFormat format = RdfFormat.fromFileName(file).orElseThrow(() ->
                new IOException("Cannot tell the RDF format from the file name: " + file));
        save(file, format, options);
    }

    @Override
    public void save(Path file, RdfFormat format, SaveOptions options) throws IOException {
        // Write to memory first: a save refused by validation or failing half-way leaves an existing file intact.
        java.io.ByteArrayOutputStream content = new java.io.ByteArrayOutputStream();
        save(content, format, options);
        Files.write(file, content.toByteArray());
    }

    @Override
    public ValidationReport validate() {
        return validate(validationOptions);
    }

    @Override
    public ValidationReport validate(ValidationOptions options) {
        if (lastValidation != null && lastValidationRevision == revision && sameChecks(options, lastValidationOptions)) {
            LOG.debug("Validation reused: the document has not changed since it was validated with these checks");
            return lastValidation;
        }
        long started = System.nanoTime();
        ValidationReport report = Validator.validate(this, options);
        lastValidation = report;
        lastValidationRevision = revision;
        lastValidationOptions = options;
        LOG.debug("Validated in {} ms: {} error(s), {} warning(s), {} finding(s) in all", (System.nanoTime() - started) / 1_000_000,
                report.errors().size(), report.warnings().size(), report.issues().size());
        return report;
    }

    /** Whether two options make validation report the same: the same checks, rules and minimum severity. */
    private static boolean sameChecks(ValidationOptions a, ValidationOptions b) {
        return a.checks().equals(b.checks()) && a.disabledRules().equals(b.disabledRules())
                && a.minimumSeverity() == b.minimumSeverity();
    }

    @Override
    public long revision() {
        return revision;
    }

    @Override
    public Optional<ValidationReport> currentValidation() {
        return lastValidationRevision == revision ? Optional.ofNullable(lastValidation) : Optional.empty();
    }

    @Override
    public ValidationOptions validationOptions() {
        return validationOptions;
    }

    @Override
    public void setValidationOptions(ValidationOptions options) {
        this.validationOptions = java.util.Objects.requireNonNull(options, "options");
    }

    @Override
    public void save(OutputStream out, RdfFormat format, SaveOptions options) throws IOException {
        if (validationOptions.validatesOnSave() && validationOptions.isEnabled()) {
            ValidationReport report = validate();
            validationOptions.reportListener().accept(report);
            if (validationOptions.rejectsSaveWithErrors() && !report.conforms()) {
                throw new IOException("Not saved: validation found " + report.errors().size() + " error(s)\n"
                        + report.errors().stream().limit(MAX_LISTED_ISSUES).map(i -> "  " + i)
                        .collect(java.util.stream.Collectors.joining("\n")));
            }
        }
        Model toWrite = options.links() == SaveOptions.Links.AS_STATED ? raw : withInverseLinks();
        try {
            if (format == RdfFormat.CANONICAL_TURTLE) {
                out.write(canonicalTurtle(toWrite).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            } else {
                java.io.ByteArrayOutputStream written = new java.io.ByteArrayOutputStream();
                RDFDataMgr.write(written, toWrite, writeFormat(format));
                // Jena writes blank nodes inside each other; what is saved must be readable again
                if (format == RdfFormat.TURTLE) DocumentLimits.checkTurtleNesting(written.toString(java.nio.charset.StandardCharsets.UTF_8));
                if (format == RdfFormat.JSON_LD) DocumentLimits.checkJsonNesting(written.toString(java.nio.charset.StandardCharsets.UTF_8));
                written.writeTo(out);
            }
        } catch (RuntimeException e) {
            throw new IOException("Could not write the document as " + format + ": " + e.getMessage(), e);
        } catch (StackOverflowError e) {
            throw new IOException("Could not write the document as " + format + ": nested too deeply");
        }
    }

    @Override
    public String contentHash() {
        return CanonicalTurtle.sha256(canonicalTurtle(withInverseLinks()));
    }

    // ---------------------------------------------------------------- location

    /** The stored state this document started from: where, its revision, and its content as the base of a merge. */
    private record Origin(ModelLocation location, String revision, byte[] content, RdfFormat format, String baseIri) {
        Origin {
            // Without a revision, the next save would overwrite the changes of others unnoticed.
            if (revision == null || revision.isEmpty()) throw new IllegalStateException("The location gave no revision: " + location.name());
        }
    }

    private Origin origin;
    /** The {@link #revision()} that is stored at the origin; -1 if the document differs from it from the start. */
    private long storedRevision = -1;
    private boolean strictIris;
    private boolean remoteContexts;

    public static GraphDocument open(ModelLocation location, LoadOptions options) throws IOException {
        ModelLocation.Stored stored = location.read();
        GraphDocument doc = load(new java.io.ByteArrayInputStream(stored.content()), stored.format(), stored.baseIri(),
                options, TypeRegistry.standard(), location.name());
        doc.origin = new Origin(location, stored.revision(), stored.content(), stored.format(), stored.baseIri());
        doc.storedRevision = doc.revision;
        return doc;
    }

    @Override
    public Optional<ModelLocation> location() {
        return Optional.ofNullable(origin).map(Origin::location);
    }

    @Override
    public boolean hasUnsavedChanges() {
        return origin == null || storedRevision != revision;
    }

    @Override
    public void save() throws IOException {
        Origin from = requireOrigin();
        if (hasUnsavedChanges()) store(from.location(), from.revision());
    }

    @Override
    public void saveAs(ModelLocation location) throws IOException {
        store(java.util.Objects.requireNonNull(location, "location"), null);
    }

    private void store(ModelLocation location, String expectedRevision) throws IOException {
        RdfFormat format = location.format();
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        save(out, format, SaveOptions.defaults());
        byte[] content = out.toByteArray();
        String stored = location.write(content, expectedRevision);
        origin = new Origin(location, stored, content, format, baseIri);
        storedRevision = revision;
    }

    @Override
    public PassMerge.Result mergeWithStored() throws IOException {
        Origin from = requireOrigin();
        ModelLocation.Stored now = from.location().read();
        PassMerge.Result result = PassMerge.threeWay(reload(from.content(), from.format(), from.baseIri()), this,
                reload(now.content(), now.format(), now.baseIri()));
        GraphDocument merged = (GraphDocument) result.merged();
        merged.origin = new Origin(from.location(), now.revision(), now.content(), now.format(), now.baseIri());
        merged.validationOptions = validationOptions;
        merged.strictIris = strictIris;
        merged.remoteContexts = remoteContexts;
        return result;
    }

    /**
     * A hash of a model's statements that ignores how values are written: every literal of an XSD type other than string
     * counts as the same.
     */
    static String hashWithoutValues(byte[] content, RdfFormat format, String base) throws IOException {
        Model raw = loadQuietly(content, format, base, LoadOptions.defaults()).raw;
        Model result = ModelFactory.createDefaultModel();
        org.apache.jena.rdf.model.Literal some = result.createTypedLiteral("", "urn:value");
        String xsd = org.apache.jena.vocabulary.XSD.getURI();
        for (Statement s : raw.listStatements().toList()) {
            String type = s.getObject().isLiteral() ? s.getObject().asLiteral().getDatatypeURI() : null;
            boolean value = type != null && type.startsWith(xsd) && !type.equals(xsd + "string");
            result.add(s.getSubject(), s.getPredicate(), value ? some : s.getObject());
        }
        return CanonicalTurtle.sha256(CanonicalTurtle.write(result, List.of()));
    }

    /** Reads a stored state for a merge: like the document, but without telling listeners or validating. */
    private GraphDocument reload(byte[] content, RdfFormat format, String base) throws IOException {
        LoadOptions options = strictIris ? LoadOptions.defaults().strict() : LoadOptions.defaults();
        return loadQuietly(content, format, base, remoteContexts ? options.allowRemoteContexts() : options);
    }

    /** Loads a stored state for a comparison: its issues were logged when the document was opened. */
    static GraphDocument loadQuietly(byte[] content, RdfFormat format, String base, LoadOptions options) throws IOException {
        return load(new java.io.ByteArrayInputStream(content), format, base, options, TypeRegistry.standard(), base, false);
    }

    private Origin requireOrigin() {
        if (origin == null) throw new IllegalStateException("The document has no location; use saveAs");
        return origin;
    }

    /**
     * The statements of the canonical form (default save statements) as canonical terms; used by the merge.
     *
     * @throws IllegalArgumentException if the canonical form refuses the document
     */
    public List<CanonicalTurtle.Terms> canonicalTerms() {
        return CanonicalTurtle.terms(withInverseLinks());
    }

    private String canonicalTurtle(Model statements) {
        return CanonicalTurtle.write(statements, processModels().stream().map(PassElement::iri).toList());
    }

    /**
     * A copy of the raw data plus the reverse direction of every link whose property (or a super-property of it)
     * has an inverse, repeated until nothing new follows. Repeating makes saving idempotent: a file saved this way
     * and loaded again is saved unchanged. For {@code b containsBehavior c} this writes {@code c belongsTo b} and,
     * as the reverse of that, {@code b contains c}. Only properties that have an inverse themselves are written,
     * not generic super-properties such as {@code hasRelationToModelComponent}.
     */
    private Model withInverseLinks() {
        Model result = ModelFactory.createDefaultModel().setNsPrefixes(raw.getNsPrefixMap()).add(raw);
        java.util.Deque<Statement> todo = new java.util.ArrayDeque<>(raw.listStatements().toList());
        while (!todo.isEmpty()) {
            Statement s = todo.pop();
            if (!s.getObject().isResource()) continue;
            for (PassInference.Source entailed : PassInference.entailed(s.getPredicate())) {
                if (!entailed.inverse() || !PassInference.hasInverse(entailed.property())) continue;
                Statement reverse = result.createStatement(s.getResource(), entailed.property(), s.getSubject());
                if (!result.contains(reverse)) {
                    result.add(reverse);
                    todo.push(reverse);
                }
            }
        }
        return result;
    }

    // ---------------------------------------------------------------- access for views and extensions

    /**
     * The document's own statements, without inferences. This is what {@link #save} writes with {@link
     * SaveOptions#linksAsStated()}; by default it adds the reverse direction of links.
     */
    public Model rawModel() {
        return raw;
    }

    /** The document's statements plus inferences over the bundled ontologies (see {@code PassInference}). Writes go to the raw data. */
    public Model model() {
        return inferred;
    }

    /** The registry used to choose views for this document's elements. */
    TypeRegistry registry() {
        return registry;
    }

    /** The view for a resource. Views are cached, so the same resource always gives the same view object. */
    GraphElement view(Resource resource) {
        Resource r = resource.inModel(inferred);
        return views.computeIfAbsent(r, key -> registry.select(this, key)
                .map(entry -> entry.factory().create(this, key))
                .orElseGet(() -> new GraphElement(this, key)));
    }

    /** Forgets the cached view of a resource, e.g. after its types changed. */
    void invalidate(Resource resource) {
        views.remove(resource.inModel(inferred));
    }

    /**
     * Creates a new element with the given type and {@code hasModelComponentID}.
     *
     * @throws IllegalArgumentException if an element with the IRI derived from {@code id} already exists
     */
    GraphElement createElement(String id, Resource type) {
        Resource r = inferred.getResource(newIri(id));
        if (raw.contains(r, null, (RDFNode) null)) {
            throw new IllegalArgumentException("An element with IRI " + r.getURI() + " already exists");
        }
        r.addProperty(RDF.type, OWL2.NamedIndividual);
        r.addProperty(RDF.type, type);
        r.addProperty(StandardPass.hasModelComponentID, id);
        invalidate(r);
        return view(r);
    }

    /**
     * An id for a new element based on {@code base}: {@code base} itself if no element has its IRI yet, else
     * {@code base_2}, {@code base_3} and so on.
     */
    String freshId(String base) {
        String id = base;
        for (int n = 2; raw.containsResource(raw.getResource(newIri(id))); n++) id = base + "_" + n;
        return id;
    }

    /**
     * Removes statements so that they no longer hold: every stated form of each one goes, including the inverse
     * direction and sub-properties, as the inference would otherwise bring it back. Keeps the inferences in step.
     */
    void remove(List<Statement> statements) {
        Set<Statement> stated = new LinkedHashSet<>();
        for (Statement s : statements) {
            if (raw.contains(s)) stated.add(s);
            if (!s.getObject().isResource()) continue;
            Resource object = s.getObject().asResource();
            for (PassInference.Source source : PassInference.entailers(s.getPredicate())) {
                stated.addAll(source.inverse()
                        ? raw.listStatements(object, source.property(), s.getSubject()).toList()
                        : raw.listStatements(s.getSubject(), source.property(), object).toList());
            }
        }
        // the listener takes out what only these statements entailed (see removed(Triple))
        if (!stated.isEmpty()) raw.remove(List.copyOf(stated));
    }

    /**
     * Deletes an element with everything that goes with it (see {@link PassElement#delete()}): every statement
     * about or pointing to any of the deleted elements is removed.
     */
    void delete(GraphElement element) {
        Set<GraphElement> doomed = deletionSet(element);
        List<Statement> statements = new ArrayList<>();
        for (GraphElement e : doomed) {
            Resource r = e.resource();
            statements.addAll(raw.listStatements(r, null, (RDFNode) null).toList());
            statements.addAll(raw.listStatements(null, null, r).toList());
        }
        remove(statements.stream().distinct().toList());
        doomed.forEach(e -> views.remove(e.resource()));
    }

    /** The element, the parts only it (or its own containers) contain, and dependents, transitively. */
    private static Set<GraphElement> deletionSet(GraphElement element) {
        Set<GraphElement> outside = new LinkedHashSet<>(element.ancestors());
        Set<GraphElement> doomed = new LinkedHashSet<>();
        doomed.add(element);
        boolean changed = true;
        while (changed) {
            changed = false;
            for (GraphElement d : List.copyOf(doomed)) {
                for (GraphElement dependent : d.dependents()) changed |= doomed.add(dependent);
                for (GraphElement part : d.partElements()) {
                    if (doomed.contains(part) || outside.contains(part)) continue;
                    boolean owned = part.containerElements().stream()
                            .allMatch(c -> doomed.contains(c) || outside.contains(c));
                    if (owned) changed |= doomed.add(part);
                }
            }
        }
        return doomed;
    }

    /** The last segment of an IRI, after {@code #} or {@code /}. */
    static String localName(String iri) {
        int cut = Math.max(iri.lastIndexOf('#'), iri.lastIndexOf('/'));
        return cut >= 0 && cut < iri.length() - 1 ? iri.substring(cut + 1) : iri;
    }

    boolean hasType(Resource element, Resource type) {
        return inferred.contains(element, RDF.type, type);
    }

    boolean isSubClassOf(Resource sub, Resource sup) {
        return hierarchy.isSubClassOf(sub.asNode(), sup.asNode());
    }

    // ---------------------------------------------------------------- keeping the deductions up to date

    /** All deductions anew, and the hierarchy; for a new document and when hierarchy statements change. */
    private void recompute() {
        hierarchy = Inference.Hierarchy.of(raw.getGraph());
        deductions.clear();
        Inference.materialize(raw.getGraph(), hierarchy).find().forEach(deductions::add);
        views.clear();
    }

    /** An added statement adds what it entails itself; as the hierarchies are closed, nothing else changes. */
    private void added(Triple t) {
        if (Inference.isHierarchy(t.getPredicate())) {
            recompute();
            return;
        }
        for (Triple c : Inference.conclusions(t, hierarchy)) deductions.add(c);
        if (t.getPredicate().equals(RDF.type.asNode())) views.remove(inferred.wrapAsResource(t.getSubject()));
    }

    /**
     * A removed statement takes out those of its conclusions that no remaining statement entails: a receive state
     * that stops being the initial state is still a state.
     */
    private void removed(Triple t) {
        if (Inference.isHierarchy(t.getPredicate())) {
            recompute();
            return;
        }
        for (Triple c : Inference.conclusions(t, hierarchy)) {
            if (!Inference.supported(c, raw.getGraph(), hierarchy)) deductions.delete(c);
        }
        if (t.getPredicate().equals(RDF.type.asNode())) views.remove(inferred.wrapAsResource(t.getSubject()));
    }

    /** Reads see the document's statements and the deductions; writes and removals go to the document's statements. */
    private static final class DocumentGraph extends Union {
        DocumentGraph(Graph statements, Graph deductions) {
            super(statements, deductions);
        }

        @Override
        public void performDelete(Triple t) {
            L.delete(t);
        }
    }

    // ---------------------------------------------------------------- helpers

    private String newIri(String id) {
        StringBuilder local = new StringBuilder();
        for (char c : id.toCharArray()) {
            local.append(Character.isLetterOrDigit(c) || c == '_' || c == '-' || c == '.' ? c : '_');
        }
        return namespaceOf(baseIri) + local;
    }

    private static String namespaceOf(String base) {
        return base.endsWith("#") || base.endsWith("/") ? base : base + "#";
    }

    private static String stripHash(String iri) {
        return iri.endsWith("#") ? iri.substring(0, iri.length() - 1) : iri;
    }

    private static Optional<String> declaredOntologyIri(Model model) {
        Set<String> iris = new LinkedHashSet<>();
        model.listSubjectsWithProperty(RDF.type, OWL2.Ontology).forEachRemaining(r -> {
            if (r.isURIResource()) iris.add(r.getURI());
        });
        return iris.stream().findFirst();
    }

    private static Lang lang(RdfFormat format) {
        return switch (format) {
            case RDF_XML -> Lang.RDFXML;
            case TURTLE, CANONICAL_TURTLE -> Lang.TURTLE;
            case N_TRIPLES -> Lang.NTRIPLES;
            case JSON_LD -> Lang.JSONLD;
        };
    }

    private static RDFFormat writeFormat(RdfFormat format) {
        return switch (format) {
            // Plain RDF/XML (one rdf:Description per element) is what other PASS tools read most reliably.
            case RDF_XML -> RDFFormat.RDFXML_PLAIN;
            case TURTLE -> RDFFormat.TURTLE_PRETTY;
            case CANONICAL_TURTLE -> throw new IllegalArgumentException("written by CanonicalTurtle");
            case N_TRIPLES -> RDFFormat.NTRIPLES;
            case JSON_LD -> RDFFormat.JSONLD_PRETTY;
        };
    }
}
