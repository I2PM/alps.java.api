/**
 * The graph-backed implementation of the API, built on Apache Jena.
 * <p>
 * A {@link net.i2pm.alps.core.GraphDocument} holds the document's RDF graph as the single source of truth.
 * Reads go through an inference layer over the bundled Standard PASS and ALPS ontologies (see
 * {@code PassInference}): subclasses, including classes defined inside a model file, are
 * recognized, and every link can be read in both directions. Writes go to the raw data, and saving writes only
 * the raw data. Element objects are thin views selected by the element's most specific registered type
 * (see {@link net.i2pm.alps.core.TypeRegistry}).
 * <p>
 * Applications normally use {@link net.i2pm.alps.api}; this package is public for extensions and for direct
 * access to the underlying Jena model.
 */
package net.i2pm.alps.core;
