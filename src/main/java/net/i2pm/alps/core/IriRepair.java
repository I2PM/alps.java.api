package net.i2pm.alps.core;

import net.i2pm.alps.api.LoadIssue;

import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds and repairs invalid IRIs in RDF/XML text before it is parsed.
 * <p>
 * PASS tools have written IRIs such as {@code ...Zeichenblatt-1#[Test]_Model} or {@code .../SID 18}, which Jena
 * rejects. The repair percent-encodes exactly the characters that can never appear in an IRI (outside an IPv6
 * host), so a valid IRI is never changed and the same invalid IRI is always repaired the same way.
 * <p>
 * Only places that hold IRIs are touched: {@code rdf:about}, {@code rdf:resource}, {@code rdf:ID},
 * {@code rdf:datatype} (for every prefix bound to the RDF namespace), {@code xml:base}, namespace declarations and
 * {@code <!ENTITY>} definitions. Entity and character references are left as they are.
 */
final class IriRepair {

    private static final String RDF_NS = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";

    private static final Pattern RDF_PREFIX = Pattern.compile(
            "xmlns:([\\w.-]+)\\s*=\\s*([\"'])(?:" + Pattern.quote(RDF_NS) + "|&rdf;)\\2");

    private static final Pattern ENTITY = Pattern.compile("<!ENTITY\\s+[^\\s\"'<>&;%]+\\s+(?:\"([^\"]*)\"|'([^']*)')\\s*>");

    /** An attribute that holds an IRI, if group 1 (for those with a prefix) is a prefix of RDF; group 3 is the value. */
    private static final Pattern IRI_ATTRIBUTE = Pattern.compile("(?<=\\s)(?:([\\w.-]+):(?:about|resource|ID|datatype)"
            + "|xml:base|xmlns(?::[\\w.-]+)?)\\s*=\\s*([\"'])(.*?)\\2", Pattern.DOTALL);

    /** Characters that are never allowed in an IRI (except brackets in an IPv6 host). */
    private static final String FORBIDDEN = " \t\r\n[]{}|\\^`\"<>";

    /** The result of scanning a document: the (possibly) repaired text and one issue per distinct invalid IRI. */
    record Result(String text, List<LoadIssue> issues) { }

    private IriRepair() { }

    /** Decodes RDF/XML bytes, honoring a byte order mark and the XML declaration's encoding. */
    static String decode(byte[] bytes) {
        if (bytes.length >= 3 && (bytes[0] & 0xFF) == 0xEF && (bytes[1] & 0xFF) == 0xBB && (bytes[2] & 0xFF) == 0xBF) {
            return new String(bytes, 3, bytes.length - 3, StandardCharsets.UTF_8);
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFE && (bytes[1] & 0xFF) == 0xFF) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16BE);
        }
        if (bytes.length >= 2 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xFE) {
            return new String(bytes, 2, bytes.length - 2, StandardCharsets.UTF_16LE);
        }
        String head = new String(bytes, 0, Math.min(bytes.length, 200), StandardCharsets.ISO_8859_1);
        Matcher m = Pattern.compile("^<\\?xml[^>]*encoding\\s*=\\s*[\"']([\\w.:-]+)[\"']").matcher(head);
        Charset charset = StandardCharsets.UTF_8;
        if (m.find()) {
            try {
                charset = Charset.forName(m.group(1));
            } catch (RuntimeException unknownCharset) {
                // keep UTF-8
            }
        }
        return new String(bytes, charset);
    }

    /**
     * Scans RDF/XML text for invalid IRIs.
     *
     * @param repair {@code true} to return repaired text and {@code IRI_REPAIRED} issues; {@code false} to leave the
     *               text unchanged and report {@code IRI_INVALID} issues (strict mode)
     */
    static Result scanRdfXml(String text, boolean repair) {
        Map<String, Found> found = new LinkedHashMap<>();
        StringBuilder out = new StringBuilder(text.length() + 64);
        Set<String> rdfPrefixes = rdfPrefixes(text);

        // Collect all IRI-valued spans (attribute values and entity definitions), then rewrite them in order.
        // span = {start, end, 1 if inside an <!ENTITY> definition}
        List<int[]> spans = new ArrayList<>();
        Matcher a = IRI_ATTRIBUTE.matcher(text);
        for (boolean more = a.find(); more; ) {
            if (a.group(1) == null || rdfPrefixes.contains(a.group(1))) {
                spans.add(new int[] {a.start(3), a.end(3), 0});
                more = a.find();
            } else {
                more = a.find(a.start() + 1);   // another namespace's attribute
            }
        }
        DocumentLimits.Doctype dtd = DocumentLimits.doctype(text);
        if (dtd != null) {
            Matcher e = ENTITY.matcher(text).region(dtd.start(), dtd.end());
            while (e.find()) {
                int group = e.group(1) != null ? 1 : 2;
                spans.add(new int[] {e.start(group), e.end(group), 1});
            }
        }
        spans.sort((x, y) -> Integer.compare(x[0], y[0]));

        int[] lineStarts = lineStarts(text);
        int pos = 0;
        for (int[] span : spans) {
            if (span[0] < pos) continue; // overlapping match (cannot normally happen)
            String value = text.substring(span[0], span[1]);
            String fixed = encode(value);
            out.append(text, pos, span[0]);
            if (!fixed.equals(value)) {
                found.computeIfAbsent(value, v -> new Found(lineOf(lineStarts, span[0]), fixed)).count++;
                // In a DTD entity value '%' starts a parameter entity reference; write it as a character reference.
                String written = span[2] == 1 ? fixed.replace("%", "&#37;") : fixed;
                out.append(repair ? written : value);
            } else {
                out.append(value);
            }
            pos = span[1];
        }
        out.append(text, pos, text.length());

        LoadIssue.Kind kind = repair ? LoadIssue.Kind.IRI_REPAIRED : LoadIssue.Kind.IRI_INVALID;
        List<LoadIssue> issues = new ArrayList<>();
        found.forEach((original, f) -> issues.add(new LoadIssue(kind, f.line, original, f.repaired, f.count)));
        return new Result(repair ? out.toString() : text, issues);
    }

    /** Percent-encodes the characters that make an IRI invalid; leaves entity/character references alone. */
    static String encode(String iri) {
        int[] host = ipv6HostRange(iri);
        StringBuilder sb = new StringBuilder(iri.length());
        for (int i = 0; i < iri.length(); i++) {
            char c = iri.charAt(i);
            if (c == '&') {
                int semi = i + 1;
                if (semi < iri.length() && iri.charAt(semi) == '#') semi++;
                int name = semi;
                while (semi < iri.length() && isReferenceCharacter(iri.charAt(semi))) semi++;
                if (semi > name && semi < iri.length() && iri.charAt(semi) == ';') {
                    sb.append(iri, i, semi + 1); // &entity; or &#123;
                    i = semi;
                    continue;
                }
            }
            boolean inIpv6Host = i >= host[0] && i < host[1];
            if (c == '%' && !(i + 2 < iri.length() && isHex(iri.charAt(i + 1)) && isHex(iri.charAt(i + 2)))) {
                sb.append("%25");
            } else if ((FORBIDDEN.indexOf(c) >= 0 && !((c == '[' || c == ']') && inIpv6Host)) || c < 0x20 || c == 0x7F) {
                sb.append(String.format(Locale.ROOT, "%%%02X", (int) c));
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    // ---------------------------------------------------------------- helpers

    private static final class Found {
        final int line;
        final String repaired;
        int count;

        Found(int line, String repaired) {
            this.line = line;
            this.repaired = repaired;
        }
    }

    private static Set<String> rdfPrefixes(String text) {
        Set<String> prefixes = new HashSet<>(Arrays.asList("rdf"));
        Matcher m = RDF_PREFIX.matcher(text);
        while (m.find()) prefixes.add(m.group(1));
        return prefixes;
    }

    /** Start and end index of the bracketed host in "scheme://[...]..." or an empty range. */
    private static int[] ipv6HostRange(String iri) {
        int scheme = iri.indexOf("://");
        if (scheme > 0 && scheme + 3 < iri.length() && iri.charAt(scheme + 3) == '[') {
            int close = iri.indexOf(']', scheme + 3);
            if (close > 0) return new int[] {scheme + 3, close + 1};
        }
        return new int[] {0, 0};
    }

    private static boolean isReferenceCharacter(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z') || "_.:-".indexOf(c) >= 0;
    }

    private static boolean isHex(char c) {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F');
    }

    static int[] lineStarts(String text) {
        List<Integer> starts = new ArrayList<>();
        starts.add(0);
        for (int i = 0; i < text.length(); i++) if (text.charAt(i) == '\n') starts.add(i + 1);
        return starts.stream().mapToInt(Integer::intValue).toArray();
    }

    static int lineOf(int[] lineStarts, int offset) {
        int idx = Arrays.binarySearch(lineStarts, offset);
        return (idx >= 0 ? idx : -idx - 2) + 1;
    }
}
