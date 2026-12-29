package net.i2pm.alps.verification;

import net.i2pm.alps.api.PassElement;

import java.util.List;
import java.util.Optional;

/**
 * One result of a verification.
 *
 * @param rule             the rule in the design document, e.g. {@code B5}
 * @param severity         how serious it is
 * @param inSpecification  the element of the specification it is about, if any
 * @param inImplementation the element of the implementing model it is about, if any
 * @param message          what is wrong, in words
 * @param path             an example run through the implementing behavior that shows it (state names), or empty
 */
public record Finding(String rule, Severity severity, Optional<Element> inSpecification,
                      Optional<Element> inImplementation, String message, List<String> path) {

    /** An element of one of the models. */
    public record Element(String name, String iri) {
        static Element of(PassElement e) {
            return new Element(Names.of(e), e.iri());
        }
    }

    public Finding {
        path = List.copyOf(path);
    }

    @Override
    public String toString() {
        return severity.text() + " [" + rule + "] " + message
                + (path.isEmpty() ? "" : " Example: " + String.join(" -> ", path));
    }
}
