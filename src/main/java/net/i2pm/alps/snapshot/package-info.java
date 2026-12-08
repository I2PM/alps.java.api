/**
 * Immutable plain-Java snapshots of a process model for fast runtime use, such as a workflow engine or a
 * simulator. Create one with {@link net.i2pm.alps.api.PassProcessModel#snapshot()}; start at
 * {@link net.i2pm.alps.snapshot.ProcessSnapshot}. This package does not use Jena: snapshots are built through the
 * public API only, and hold no reference to the document.
 */
package net.i2pm.alps.snapshot;
