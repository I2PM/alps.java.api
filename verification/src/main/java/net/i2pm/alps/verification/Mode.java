package net.i2pm.alps.verification;

/** How to treat what neither model describes (rule M5). */
public enum Mode {
    /** Unknown things stay unknown: they give a warning, or "not checked" where a rule depends on them. */
    OPEN_WORLD,
    /** Everything must be available: unknown things are errors. */
    STRICT
}
