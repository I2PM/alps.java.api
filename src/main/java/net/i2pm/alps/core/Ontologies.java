package net.i2pm.alps.core;

import net.i2pm.alps.core.vocab.Alps;
import net.i2pm.alps.core.vocab.StandardPass;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.ModelFactory;
import org.apache.jena.riot.Lang;
import org.apache.jena.riot.RDFParser;
import org.apache.jena.sys.JenaSystem;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;

/** The ontologies bundled with the library, loaded once and shared read-only by all documents. */
final class Ontologies {

    /** Bundled Standard PASS ontology file. */
    public static final String STANDARD_PASS_FILE = "standard_PASS_ont_v_1.1.0.owl";
    /** Bundled ALPS ontology file. */
    public static final String ALPS_FILE = "ALPS_ont_v_0.9.0.owl";

    /** Ontology IRI of Standard PASS, as used in {@code owl:imports}. */
    public static final String STANDARD_PASS_IRI = withoutHash(StandardPass.NS);
    /** Ontology IRI of ALPS, as used in {@code owl:imports}. */
    public static final String ALPS_IRI = withoutHash(Alps.NS);

    private static final String RESOURCE_DIR = "/net/i2pm/alps/ontology/";

    private Ontologies() { }

    private static final class Holder {
        static final Model SCHEMA = loadSchema();
    }

    /** The Standard PASS and ALPS ontologies merged into one model. Do not modify it. */
    public static Model schema() {
        return Holder.SCHEMA;
    }

    private static Model loadSchema() {
        JenaSystem.init();
        Model schema = ModelFactory.createDefaultModel();
        read(schema, STANDARD_PASS_FILE, STANDARD_PASS_IRI);
        read(schema, ALPS_FILE, ALPS_IRI);
        return schema;
    }

    private static void read(Model target, String file, String base) {
        try (InputStream in = Ontologies.class.getResourceAsStream(RESOURCE_DIR + file)) {
            if (in == null) throw new IllegalStateException("Bundled ontology missing from the jar: " + file);
            RDFParser.source(in).lang(Lang.RDFXML).base(base).parse(target);
        } catch (IOException e) {
            throw new UncheckedIOException("Could not read bundled ontology " + file, e);
        }
    }

    private static String withoutHash(String ns) {
        return ns.endsWith("#") ? ns.substring(0, ns.length() - 1) : ns;
    }
}
