package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassElement;

/** Names of elements for people. */
final class Names {

    private Names() { }

    /** The label, else the ID, else the local name; on one line. */
    static String of(PassElement e) {
        return e.label().filter(s -> !s.isBlank()).or(e::id).filter(s -> !s.isBlank())
                .orElseGet(() -> local(e.iri())).strip().replaceAll("\\s+", " ");
    }

    static String quoted(PassElement e) {
        return '"' + of(e) + '"';
    }

    static String local(String iri) {
        return iri.substring(namespace(iri).length());
    }

    /** The IRI up to and including the last {@code #}, or else the last {@code /}. */
    static String namespace(String iri) {
        int cut = iri.lastIndexOf('#');
        return iri.substring(0, (cut >= 0 ? cut : iri.lastIndexOf('/')) + 1);
    }
}
