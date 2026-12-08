/**
 * Public API of alps.java.api: plain Java interfaces for PASS process models.
 * <p>
 * Applications should depend on this package only. It exposes no Apache Jena types, so the storage
 * behind it (an in-memory Jena graph today, possibly a remote graph store later) can change without
 * breaking callers. Start with {@link net.i2pm.alps.api.PassDocument#load(java.nio.file.Path)} or
 * {@link net.i2pm.alps.api.PassDocument#create(String)}.
 * <p>
 * Conventions: lists returned by the API are unmodifiable; values that may be missing are {@code Optional}, never
 * {@code null}. Within a major version this package and {@link net.i2pm.alps.snapshot} only grow: new methods,
 * types and enum constants may appear in minor versions (so a {@code switch} over an enum needs a default branch),
 * nothing is removed or changed incompatibly. Interfaces are meant to be implemented only by the library.
 */
package net.i2pm.alps.api;
