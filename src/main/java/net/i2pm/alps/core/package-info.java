/**
 * The graph-backed implementation of the API, built on Apache Jena.
 * <p>
 * A {@link net.i2pm.alps.core.GraphDocument} holds the document's RDF graph as the single source of truth.
 * Reads go through an inference layer over the bundled Standard PASS and ALPS ontologies (see
 * {@code PassInference}): subclasses, including classes defined inside a model file, are
 * recognized, and every link can be read in both directions. Writes go to the raw data, and saving writes only
 * the raw data. Element objects are thin views selected by the element's most specific registered type
 * (see {@code TypeRegistry}).
 * <p>
 * Internal: applications use {@link net.i2pm.alps.api} and {@link net.i2pm.alps.snapshot}, which hold the
 * compatibility promise of the version number. The one public entry here is {@link net.i2pm.alps.core.GraphDocument}
 * (what {@code PassDocument.load} and {@code create} return), and its {@link net.i2pm.alps.core.GraphDocument#rawModel()}
 * and {@link net.i2pm.alps.core.GraphDocument#model()} for direct access to the Jena graph, e.g. for SPARQL. Other
 * members of this package and of {@code core.vocab} may change in any release.
 */
package net.i2pm.alps.core;
