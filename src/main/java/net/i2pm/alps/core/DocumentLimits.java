package net.i2pm.alps.core;

import org.apache.jena.riot.RiotException;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Protects loading against files made to do harm: small files that become huge in memory (XML entities that contain
 * entities), and nesting so deep that a parser runs out of stack. The limits are far above what models need, and the
 * same in every PASS library (alps.conformance's FORMAT.md), so a file is refused everywhere or nowhere.
 * <p>
 * XML entities are replaced here, before the XML parser sees the document. The parser then gets no DTD at all, so
 * external entities are never read, and how many entity references a file may have does not depend on the Java version
 * (Java 24 allows 2,500, which models with many elements exceed).
 */
final class DocumentLimits {

    /** Entities may add this many characters to a document, or ten times its length if that is more. */
    static final int MAX_ENTITY_GROWTH = 10_000_000;
    /** How deep entities may contain entities. */
    static final int MAX_ENTITY_DEPTH = 20;
    /** Open XML elements, or open brackets in Turtle and N-Triples. */
    static final int MAX_NESTING = 100;
    /** Open objects and arrays in JSON-LD. */
    static final int MAX_JSON_NESTING = 60;

    private static final Pattern INTERNAL_ENTITY =
            Pattern.compile("<!ENTITY\\s+([^\\s\"'<>&;%]+)\\s+(?:\"([^\"]*)\"|'([^']*)')\\s*>");
    private static final Set<String> PREDEFINED = Set.of("amp", "lt", "gt", "quot", "apos");

    private DocumentLimits() { }

    // ---------------------------------------------------------------- the DTD

    /** Where the document type declaration is, from {@code <!DOCTYPE} to after its {@code >}. */
    record Doctype(int start, int end) { }

    /** The document type declaration before the root element, or null; refuses one that does not end. */
    static Doctype doctype(String text) {
        int i = 0;
        while (i < text.length()) {
            if (Character.isWhitespace(text.charAt(i)) || text.charAt(i) == '\uFEFF') i++;
            else if (text.startsWith("<?", i)) i = after(text, "?>", i + 2);
            else if (text.startsWith("<!--", i)) i = after(text, "-->", i + 4);
            else break;
        }
        if (!text.startsWith("<!DOCTYPE", i)) return null;
        int start = i;
        boolean inSubset = false;
        i += "<!DOCTYPE".length();
        while (i < text.length()) {
            char c = text.charAt(i);
            if (text.startsWith("<!--", i)) i = after(text, "-->", i + 4);
            else if (text.startsWith("<?", i)) i = after(text, "?>", i + 2);
            else if (c == '"' || c == '\'') i = after(text, String.valueOf(c), i + 1);
            else if (inSubset && text.startsWith("<!", i)) i = declarationEnd(text, i);
            else if (c == '[') {
                inSubset = true;
                i++;
            } else if (c == ']') {
                inSubset = false;
                i++;
            } else if (c == '>' && !inSubset) return new Doctype(start, i + 1);
            else i++;
        }
        throw new RiotException("the document type declaration does not end");
    }

    private static int declarationEnd(String text, int i) {
        for (i += 2; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '>') return i + 1;
            if (c == '"' || c == '\'') i = after(text, String.valueOf(c), i + 1) - 1;
        }
        return i;
    }

    /** The index after the next {@code end}, or the text's length. */
    private static int after(String text, String end, int from) {
        int at = text.indexOf(end, from);
        return at < 0 ? text.length() : at + end.length();
    }

    // ---------------------------------------------------------------- entities

    /**
     * The document without its DTD and with its own entities ({@code &sid;} after {@code <!ENTITY sid "...">})
     * replaced by their values. The DTD becomes as many line breaks as it had, so line numbers stay the same.
     * Predefined entities and character references are left to the parser. Without a DTD, the text itself.
     *
     * @throws RiotException if entities make the document too large, contain themselves, or are not defined in the
     *                     document (external entities are never read)
     */
    static String expandEntities(String text) {
        Doctype dtd = doctype(text);
        if (dtd == null) return text;
        Entities entities = new Entities(Math.max(MAX_ENTITY_GROWTH, 10L * text.length()));
        int i = dtd.start() + "<!DOCTYPE".length();
        while (i < dtd.end()) {
            if (text.startsWith("<!--", i)) i = after(text, "-->", i + 4);
            else if (text.startsWith("<?", i)) i = after(text, "?>", i + 2);
            else if (text.startsWith("<!", i)) {
                int end = declarationEnd(text, i);
                Matcher m = INTERNAL_ENTITY.matcher(text).region(i, end);
                if (m.matches() && !PREDEFINED.contains(m.group(1))) {
                    entities.stated.putIfAbsent(m.group(1), characters(m.group(2) != null ? m.group(2) : m.group(3)));
                }
                i = end;
            } else i++;
        }

        StringBuilder out = new StringBuilder(text.length() + 64).append(text, 0, dtd.start());
        for (int k = dtd.start(); k < dtd.end(); k++) if (text.charAt(k) == '\n') out.append('\n');
        i = dtd.end();
        while (i < text.length()) {
            int end;
            if (text.startsWith("<!--", i)) out.append(text, i, end = after(text, "-->", i + 4));
            else if (text.startsWith("<![CDATA[", i)) out.append(text, i, end = after(text, "]]>", i + 9));
            else if (text.startsWith("<?", i)) out.append(text, i, end = after(text, "?>", i + 2));
            else if (text.charAt(i) == '<') {
                end = tagEnd(text, i);
                entities.replace(text, i, end, true, out, 0);
            } else {
                end = text.indexOf('<', i);
                if (end < 0) end = text.length();
                entities.replace(text, i, end, false, out, 0);
            }
            i = end;
        }
        return out.toString();
    }

    /** The character references in an entity's definition that count when it is defined: {@code &} and {@code %}. */
    private static String characters(String value) {
        return value.replaceAll("&#(?:37|[xX]25);", "%").replaceAll("&#(?:38|[xX]26);", "&");
    }

    /** The index after a tag's {@code >}; a {@code >} inside an attribute value does not end it. */
    private static int tagEnd(String text, int i) {
        return declarationEnd(text, i - 1);
    }

    private static final class Entities {
        final Map<String, String> stated = new HashMap<>();
        private final Map<String, String> expanded = new HashMap<>();
        private final Set<String> open = new HashSet<>();
        private long left;

        Entities(long growth) {
            this.left = growth;
        }

        /** Appends a part of a text with its entity references replaced; in a tag, quotes in values are escaped. */
        void replace(String text, int from, int to, boolean inTag, StringBuilder out, int depth) {
            int copied = from;
            for (int amp = from; amp < to; amp++) {
                if (text.charAt(amp) != '&') continue;
                int end = amp + 1;
                while (end < to && isNameCharacter(text.charAt(end))) end++;
                if (end == amp + 1 || end >= to || text.charAt(end) != ';') continue; // &#38; or not a reference
                String name = text.substring(amp + 1, end);
                if (PREDEFINED.contains(name)) continue;
                String value = value(name, depth);
                if (inTag) value = value.replace("\"", "&#34;").replace("'", "&#39;");
                left -= value.length();
                if (left < 0) throw new RiotException("its entities make the document too large");
                out.append(text, copied, amp).append(value);
                copied = end + 1;
            }
            out.append(text, copied, to);
        }

        private String value(String name, int depth) {
            String known = expanded.get(name);
            if (known != null) return known;
            String value = stated.get(name);
            if (value == null) {
                throw new RiotException("the entity &" + name + "; is not defined in the document (external entities are not read)");
            }
            if (!open.add(name)) throw new RiotException("the entity &" + name + "; contains itself");
            if (depth >= MAX_ENTITY_DEPTH) throw new RiotException("entities contain entities more than " + MAX_ENTITY_DEPTH + " levels deep");
            StringBuilder out = new StringBuilder();
            replace(value, 0, value.length(), false, out, depth + 1);
            open.remove(name);
            expanded.put(name, out.toString());
            return out.toString();
        }

        private static boolean isNameCharacter(char c) {
            return c > ' ' && "\"'<>&;%#".indexOf(c) < 0;
        }
    }

    // ---------------------------------------------------------------- nesting

    /** Refuses RDF/XML with more than {@link #MAX_NESTING} open elements. */
    static void checkXmlNesting(String text) {
        int depth = 0;
        for (int i = text.indexOf('<'); i >= 0; i = text.indexOf('<', i)) {
            if (text.startsWith("<!--", i)) i = after(text, "-->", i + 4);
            else if (text.startsWith("<![CDATA[", i)) i = after(text, "]]>", i + 9);
            else if (text.startsWith("<?", i)) i = after(text, "?>", i + 2);
            else {
                int end = tagEnd(text, i);
                if (text.startsWith("</", i)) depth--;
                else if (!text.startsWith("<!", i) && !(end - i > 2 && text.charAt(end - 2) == '/')
                        && ++depth > MAX_NESTING) throw tooDeep(MAX_NESTING);
                i = end;
            }
        }
    }

    /** Refuses Turtle or N-Triples with more than {@link #MAX_NESTING} open brackets. */
    static void checkTurtleNesting(String text) {
        int depth = 0;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\\' -> i++;                               // an escaped character of a name
                case '#' -> i = after(text, "\n", i) - 1;       // a comment
                case '"', '\'' -> i = turtleStringEnd(text, i, c) - 1;
                case '<' -> {
                    if (text.startsWith("<<", i)) {
                        i++;
                        depth++;
                    } else i = after(text, ">", i) - 1;         // an IRI
                }
                case '>' -> {
                    if (text.startsWith(">>", i)) i++;
                    depth--;
                }
                case '[', '(', '{' -> depth++;
                case ']', ')', '}' -> depth--;
                default -> { }
            }
            if (depth > MAX_NESTING) throw tooDeep(MAX_NESTING);
        }
    }

    private static int turtleStringEnd(String text, int i, char quote) {
        String three = String.valueOf(quote).repeat(3);
        boolean isLong = text.startsWith(three, i);
        for (i += isLong ? 3 : 1; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\\') i++;
            else if (isLong ? text.startsWith(three, i) : c == quote || c == '\n') return i + (isLong ? 3 : 1);
        }
        return text.length();
    }

    /** Refuses JSON with more than {@link #MAX_JSON_NESTING} open objects and arrays. */
    static void checkJsonNesting(String text) {
        int depth = 0;
        boolean inString = false;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (inString) {
                if (c == '\\') i++;
                else if (c == '"') inString = false;
            } else if (c == '"') inString = true;
            else if (c == '{' || c == '[') {
                if (++depth > MAX_JSON_NESTING) throw tooDeep(MAX_JSON_NESTING);
            } else if (c == '}' || c == ']') depth--;
        }
    }

    private static RiotException tooDeep(int limit) {
        return new RiotException("nested more than " + limit + " levels deep");
    }
}
