package net.i2pm.alps.core;

import org.apache.jena.datatypes.DatatypeFormatException;
import org.apache.jena.datatypes.TypeMapper;
import org.apache.jena.datatypes.xsd.impl.XSDDurationType;
import org.apache.jena.sys.JenaSystem;

import java.math.BigInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * When a duration literal is valid, as all PASS libraries decide it (FORMAT.md in alps.conformance): its text, without
 * spaces, tabs, line feeds and carriage returns at either end, matches the XML Schema lexical form of its type, and its years, months, days, hours and
 * minutes are at most 2,147,483,647 each (Jena's limit). The seconds have no limit.
 * <p>
 * This is Jena's own decision, except that Jena's {@code xsd:duration} throws a {@link NumberFormatException} out of the
 * parser for seconds above 2,147,483,647 or for some long fractions, so that such a document could not be loaded at
 * all. {@link #register()} puts an {@code xsd:duration} type in Jena's {@link TypeMapper} that decides those values by
 * the rule instead (they are valid, like the same text as {@code xsd:dayTimeDuration}). It is registered once per JVM,
 * before the first document is loaded; other values are decided by Jena as before.
 */
final class Durations {

    private static final Pattern DURATION = Pattern.compile(
            "[ \\t\\n\\r]*-?P(?=[0-9]|T[0-9])(?:([0-9]+)Y)?(?:([0-9]+)M)?(?:([0-9]+)D)?(?:T(?=[0-9])(?:([0-9]+)H)?(?:([0-9]+)M)?(?:[0-9]+(?:\\.[0-9]+)?S)?)?[ \\t\\n\\r]*");
    private static final BigInteger INT_MAX = BigInteger.valueOf(Integer.MAX_VALUE);

    private Durations() { }

    /** Whether the text is a valid {@code xsd:duration} by the rule above. */
    static boolean isValidDuration(String lexicalForm) {
        Matcher m = DURATION.matcher(lexicalForm);
        if (!m.matches()) return false;
        for (int g = 1; g <= 5; g++) {
            String part = m.group(g);
            if (part != null && new BigInteger(part).compareTo(INT_MAX) > 0) return false;
        }
        return true;
    }

    /** Registers the {@code xsd:duration} type that does not throw (idempotent). */
    static void register() {
        Holder.REGISTERED.hashCode();
    }

    private static final class Holder {
        static final Object REGISTERED = registerOnce();

        private static Object registerOnce() {
            JenaSystem.init(); // the TypeMapper exists only once Jena is initialized
            TypeMapper.getInstance().registerDatatype(new SafeDurationType());
            return Boolean.TRUE;
        }
    }

    /** Jena's {@code xsd:duration}, deciding the values Jena cannot parse by the rule instead of throwing. */
    private static final class SafeDurationType extends XSDDurationType {

        @Override
        public boolean isValid(String lexicalForm) {
            // as BaseDatatype.isValid: valid if Jena can parse it; not via this.parse, which hides the exception
            try {
                super.parse(lexicalForm);
                return true;
            } catch (DatatypeFormatException e) {
                return false;
            } catch (NumberFormatException e) {
                return isValidDuration(lexicalForm);
            }
        }

        @Override
        public Object parse(String lexicalForm) throws DatatypeFormatException {
            try {
                return super.parse(lexicalForm);
            } catch (NumberFormatException e) {
                // valid, but beyond what Jena's duration value can hold: a literal without a value, as for any
                // literal whose value Jena cannot compute
                throw new DatatypeFormatException(lexicalForm, this, "beyond the range of Jena's duration values");
            }
        }
    }
}
