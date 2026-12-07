/**
 * Public API of alps.java.api: plain Java interfaces for PASS process models.
 * <p>
 * Applications should depend on this package only. It exposes no Apache Jena types, so the storage
 * behind it (an in-memory Jena graph today, possibly a remote graph store later) can change without
 * breaking callers. Start with {@link net.i2pm.alps.api.PassDocument#load(java.nio.file.Path)} or
 * {@link net.i2pm.alps.api.PassDocument#create(String)}.
 */
package net.i2pm.alps.api;
