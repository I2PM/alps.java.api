package net.i2pm.alps.core;

import org.apache.jena.datatypes.xsd.XSDDatatype;
import org.apache.jena.rdf.model.Literal;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.RDFNode;
import org.apache.jena.rdf.model.Resource;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.vocabulary.RDF;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Writes a model in the canonical Turtle form of alps.conformance's FORMAT.md: one statement per line, sorted, with
 * fixed prefixes and blank node names computed from their content, so that every PASS library writes the same text
 * for the same statements. Made for git: a change to a model changes single lines.
 */
public final class CanonicalTurtle {

    private static final String[][] PREFIXES = {
            {"alps", "http://www.imi.kit.edu/abstract-pass-ont#"},
            {"owl", "http://www.w3.org/2002/07/owl#"},
            {"pass", "http://www.i2pm.net/standard-pass-ont#"},
            {"rdf", "http://www.w3.org/1999/02/22-rdf-syntax-ns#"},
            {"rdfs", "http://www.w3.org/2000/01/rdf-schema#"},
            {"xsd", "http://www.w3.org/2001/XMLSchema#"},
    };
    private static final Pattern LOCAL = Pattern.compile("[A-Za-z_][A-Za-z0-9_-]*");
    /** The language tags Turtle can write (its LANGTAG production). */
    private static final Pattern TURTLE_LANGUAGE = Pattern.compile("[a-zA-Z]+(-[a-zA-Z0-9]+)*");

    private CanonicalTurtle() {
    }

    /**
     * The canonical Turtle text of {@code model}. {@code processModelIris} decide the default prefix {@code :}.
     *
     * @throws IllegalArgumentException if the blank nodes do not form trees (one is the object of several statements,
     *                                  or can reach itself)
     */
    public static String write(Model model, List<String> processModelIris) {
        List<Statement> statements = model.listStatements().toList();
        Map<Resource, String> names = blankNodeNames(statements);

        Map<String, String> prefixes = new LinkedHashMap<>();   // prefix name -> namespace, in the order written
        String namespace = sharedNamespace(processModelIris);
        if (namespace != null) prefixes.put("", namespace);
        for (String[] p : PREFIXES) prefixes.put(p[0], p[1]);

        record Line(String key, String subject, String text) {
        }
        List<Line> lines = new ArrayList<>(statements.size());
        for (Statement s : statements) {
            String subject = term(s.getSubject(), names);
            String key = subject + " " + iri(s.getPredicate().getURI()) + " " + term(s.getObject(), names) + " .";
            String text = shortTerm(s.getSubject(), names, prefixes) + " "
                    + (s.getPredicate().equals(RDF.type) ? "a" : shortIri(s.getPredicate().getURI(), prefixes)) + " "
                    + shortTerm(s.getObject(), names, prefixes) + " .";
            lines.add(new Line(key, subject, text));
        }
        lines.sort(Comparator.comparing(Line::key));

        StringBuilder out = new StringBuilder();
        prefixes.forEach((name, ns) -> out.append("@prefix ").append(name).append(": ").append(iri(ns)).append(" .\n"));
        String previous = null;
        for (Line l : lines) {
            if (!l.subject().equals(previous)) out.append('\n');
            out.append(l.text()).append('\n');
            previous = l.subject();
        }
        return out.toString();
    }

    /** A statement as its three canonical terms (full IRIs, canonical blank node names), as in the sort key. */
    public record Terms(String subject, String predicate, String object) {
        /** The sort key: the N-Triples line. */
        public String line() {
            return subject + " " + predicate + " " + object + " .";
        }
    }

    /**
     * The statements of {@code model} as canonical terms, with the same refusals as {@link #write}.
     *
     * @throws IllegalArgumentException as {@link #write}
     */
    public static List<Terms> terms(Model model) {
        List<Statement> statements = model.listStatements().toList();
        Map<Resource, String> names = blankNodeNames(statements);
        List<Terms> result = new ArrayList<>(statements.size());
        for (Statement s : statements) {
            result.add(new Terms(term(s.getSubject(), names), iri(s.getPredicate().getURI()), term(s.getObject(), names)));
        }
        return result;
    }

    /** The full term of an IRI, as in the sort key. */
    public static String iriTerm(String iri) {
        return iri(iri);
    }

    /** The lowercase hexadecimal SHA-256 of the UTF-8 bytes of {@code text}. */
    public static String sha256(String text) {
        return sha256(text.getBytes(StandardCharsets.UTF_8));
    }

    /** The lowercase hexadecimal SHA-256 of {@code bytes}. */
    public static String sha256(byte[] bytes) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(bytes);
            StringBuilder hex = new StringBuilder(64);
            for (byte b : digest) hex.append(Character.forDigit((b >> 4) & 0xF, 16)).append(Character.forDigit(b & 0xF, 16));
            return hex.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }

    // ---------------------------------------------------------------- blank nodes

    private static Map<Resource, String> blankNodeNames(List<Statement> statements) {
        Map<Resource, List<Statement>> outgoing = new HashMap<>();
        Map<Resource, Statement> incoming = new HashMap<>();
        Set<Resource> blank = new HashSet<>();
        for (Statement s : statements) {
            if (s.getSubject().isAnon()) {
                blank.add(s.getSubject());
                outgoing.computeIfAbsent(s.getSubject(), k -> new ArrayList<>()).add(s);
            }
            if (s.getObject().isAnon()) {
                Resource b = s.getObject().asResource();
                blank.add(b);
                if (incoming.put(b, s) != null) {
                    throw new IllegalArgumentException(
                            "Cannot write canonical Turtle: a blank node is the object of several statements");
                }
            }
        }
        if (blank.isEmpty()) return Map.of();

        // First the blank nodes that hang on nothing or on an IRI, then, level by level, those below them. As each is
        // the object of at most one statement, this finds every blank node once, except those on a cycle.
        List<List<Resource>> levels = new ArrayList<>();
        List<Resource> level = blank.stream()
                .filter(b -> !incoming.containsKey(b) || !incoming.get(b).getSubject().isAnon()).toList();
        int reached = 0;
        while (!level.isEmpty()) {
            levels.add(level);
            reached += level.size();
            List<Resource> next = new ArrayList<>();
            for (Resource b : level) {
                for (Statement s : outgoing.getOrDefault(b, List.of())) {
                    if (s.getObject().isAnon()) next.add(s.getObject().asResource());
                }
            }
            level = next;
        }
        if (reached != blank.size()) {
            throw new IllegalArgumentException("Cannot write canonical Turtle: blank nodes that can reach themselves");
        }

        // from the innermost level outwards, without recursion: nesting may be deeper than the stack
        Map<Resource, String> content = new HashMap<>();
        for (int i = levels.size() - 1; i >= 0; i--) {
            for (Resource b : levels.get(i)) content.put(b, content(b, outgoing, content));
        }

        Map<Resource, String> names = new HashMap<>();
        for (List<Resource> named : levels) {
            Map<String, List<Resource>> byKey = new HashMap<>();
            for (Resource b : named) {
                Statement in = incoming.get(b);
                String key = in == null ? content.get(b)
                        : sha256(term(in.getSubject(), names) + " " + iri(in.getPredicate().getURI()) + " " + content.get(b));
                byKey.computeIfAbsent(key, k -> new ArrayList<>()).add(b);
            }
            byKey.forEach((key, group) -> {
                for (int i = 0; i < group.size(); i++) {
                    names.put(group.get(i), "b" + key.substring(0, 16) + (i == 0 ? "" : "_" + (i + 1)));
                }
            });
        }
        return names;
    }

    /** The content hash of a blank node, once those of the blank nodes below it are known. */
    private static String content(Resource b, Map<Resource, List<Statement>> outgoing, Map<Resource, String> content) {
        List<String> lines = new ArrayList<>();
        for (Statement s : outgoing.getOrDefault(b, List.of())) {
            RDFNode o = s.getObject();
            String object = o.isAnon() ? "_:" + content.get(o.asResource()) : term(o, Map.of());
            lines.add(iri(s.getPredicate().getURI()) + " " + object + "\n");
        }
        lines.sort(Comparator.naturalOrder());
        return sha256(String.join("", lines));
    }

    // ---------------------------------------------------------------- terms

    /** The full form of a term, as in the sort key. */
    private static String term(RDFNode node, Map<Resource, String> names) {
        if (node.isAnon()) return "_:" + names.get(node.asResource());
        if (node.isURIResource()) return iri(node.asResource().getURI());
        return literal(node.asLiteral(), null);
    }

    private static String shortTerm(RDFNode node, Map<Resource, String> names, Map<String, String> prefixes) {
        if (node.isAnon()) return "_:" + names.get(node.asResource());
        if (node.isURIResource()) return shortIri(node.asResource().getURI(), prefixes);
        return literal(node.asLiteral(), prefixes);
    }

    private static String shortIri(String iri, Map<String, String> prefixes) {
        String bestName = null;
        String bestNs = "";
        for (Map.Entry<String, String> p : prefixes.entrySet()) {
            String ns = p.getValue();
            if (iri.startsWith(ns) && ns.length() > bestNs.length() && LOCAL.matcher(iri.substring(ns.length())).matches()) {
                bestName = p.getKey();
                bestNs = ns;
            }
        }
        return bestName == null ? iri(iri) : bestName + ":" + iri.substring(bestNs.length());
    }

    private static String iri(String iri) {
        StringBuilder out = new StringBuilder(iri.length() + 2).append('<');
        for (int i = 0; i < iri.length(); i++) {
            char c = iri.charAt(i);
            if (c <= 0x20 || "<>\"{}|^`\\".indexOf(c) >= 0) out.append(String.format("\\u%04X", (int) c));
            else i = appendChar(out, iri, i);
        }
        return out.append('>').toString();
    }

    private static String literal(Literal literal, Map<String, String> prefixes) {
        StringBuilder out = new StringBuilder().append('"');
        String text = literal.getLexicalForm();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            switch (c) {
                case '\b' -> out.append("\\b");
                case '\t' -> out.append("\\t");
                case '\n' -> out.append("\\n");
                case '\f' -> out.append("\\f");
                case '\r' -> out.append("\\r");
                case '"' -> out.append("\\\"");
                case '\\' -> out.append("\\\\");
                default -> {
                    if (c < 0x20 || c == 0x7F) out.append(String.format("\\u%04X", (int) c));
                    else i = appendChar(out, text, i);
                }
            }
        }
        out.append('"');
        String language = literal.getLanguage();
        if (language != null && !language.isEmpty()) {
            if (!TURTLE_LANGUAGE.matcher(language).matches()) {
                throw new IllegalArgumentException("Cannot write canonical Turtle: the language tag \"" + language
                        + "\" cannot be written in Turtle");
            }
            out.append('@').append(language);
        } else {
            String datatype = literal.getDatatypeURI();
            if (datatype != null && !datatype.equals(XSDDatatype.XSDstring.getURI())) {
                out.append("^^").append(prefixes == null ? iri(datatype) : shortIri(datatype, prefixes));
            }
        }
        return out.toString();
    }

    /**
     * Appends the character at {@code i}, a surrogate pair as a whole, and an unpaired surrogate (possible in text
     * from JSON-LD) as U+FFFD; returns the index of the last char used.
     */
    private static int appendChar(StringBuilder out, String text, int i) {
        char c = text.charAt(i);
        if (Character.isHighSurrogate(c) && i + 1 < text.length() && Character.isLowSurrogate(text.charAt(i + 1))) {
            out.append(c).append(text.charAt(i + 1));
            return i + 1;
        }
        out.append(Character.isSurrogate(c) ? '\uFFFD' : c);
        return i;
    }

    /** The namespace all process models share, or null. */
    private static String sharedNamespace(List<String> processModelIris) {
        String shared = null;
        for (String iri : processModelIris) {
            int cut = iri.lastIndexOf('#');
            if (cut < 0) cut = iri.lastIndexOf('/');
            if (cut < 0) return null;
            String ns = iri.substring(0, cut + 1);
            if (shared != null && !shared.equals(ns)) return null;
            shared = ns;
        }
        return shared;
    }
}
