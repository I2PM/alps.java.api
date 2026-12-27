package net.i2pm.alps.core;

import net.i2pm.alps.api.LoadIssue;
import org.apache.jena.datatypes.RDFDatatype;
import org.apache.jena.rdf.model.Literal;
import org.apache.jena.rdf.model.Model;
import org.apache.jena.rdf.model.Statement;
import org.apache.jena.riot.RiotException;
import org.apache.jena.riot.system.ErrorHandler;
import org.apache.jena.vocabulary.RDF;
import org.apache.jena.vocabulary.XSD;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Finds literals whose lexical form does not match their datatype, such as {@code "P1DT"^^xsd:dayTimeDuration}.
 * <p>
 * Jena keeps such literals unchanged and only warns while parsing. The library reports them as
 * {@link LoadIssue.Kind#LITERAL_INVALID} instead: the facts (value, datatype, property, element) come from the
 * loaded model, the line numbers from the parser's warnings.
 */
final class LiteralCheck {

    private static final Logger LOG = LoggerFactory.getLogger(GraphDocument.class);

    /** Jena's wording for an ill-formed literal; used only to pick up the line number. */
    private static final Pattern LEXICAL_WARNING = Pattern.compile("^Lexical form '(.*)' not valid for datatype", Pattern.DOTALL);

    private LiteralCheck() { }

    /**
     * Parser error handler: remembers the line of each invalid-literal warning instead of logging it (the literal is
     * reported as a {@link LoadIssue}), logs other warnings, and stops on errors like Jena's default handler.
     */
    static final class ParserMessages implements ErrorHandler {
        private final String source;
        private final Map<String, Integer> literalLines = new HashMap<>();

        ParserMessages(String source) {
            this.source = source;
        }

        @Override
        public void warning(String message, long line, long col) {
            Matcher m = LEXICAL_WARNING.matcher(message);
            if (m.find()) {
                if (line > 0) literalLines.putIfAbsent(m.group(1), (int) line);
            } else {
                LOG.warn("{}: {}{}", source, message, position(line, col));
            }
        }

        @Override
        public void error(String message, long line, long col) {
            throw new RiotException(message + position(line, col));
        }

        @Override
        public void fatal(String message, long line, long col) {
            throw new RiotException(message + position(line, col));
        }

        private static String position(long line, long col) {
            return line > 0 ? " (line " + line + (col > 0 ? ", column " + col : "") + ")" : "";
        }
    }

    private record Key(String lexicalForm, String datatype) { }

    private static final class Found {
        final String property;
        final String element;
        int count;

        Found(String property, String element) {
            this.property = property;
            this.element = element;
        }
    }

    /** One issue per distinct (value, datatype), ordered by line. {@code sourceText} may be {@code null}. */
    static List<LoadIssue> check(Model raw, ParserMessages messages, String sourceText) {
        Map<Key, Found> found = new LinkedHashMap<>();
        for (Statement s : raw.listStatements().toList()) {
            if (!s.getObject().isLiteral()) continue;
            Literal literal = s.getObject().asLiteral();
            RDFDatatype type = literal.getDatatype();
            if (type == null || type.getURI().equals(XSD.xstring.getURI()) || type.getURI().equals(RDF.langString.getURI())) {
                continue;
            }
            if (!type.isValid(literal.getLexicalForm())) {
                String element = s.getSubject().isURIResource() ? "<" + s.getSubject().getURI() + ">" : "a blank node";
                found.computeIfAbsent(new Key(literal.getLexicalForm(), type.getURI()),
                        k -> new Found(s.getPredicate().getLocalName(), element)).count++;
            }
        }
        int[] lineStarts = found.isEmpty() || sourceText == null ? new int[0] : IriRepair.lineStarts(sourceText);
        List<LoadIssue> issues = new ArrayList<>();
        found.forEach((key, f) -> {
            Integer noted = messages.literalLines.get(key.lexicalForm());
            int line = noted != null ? noted : lineOf(sourceText, lineStarts, key.lexicalForm());
            String detail = "for " + shortName(key.datatype()) + " in " + f.property + " of " + f.element;
            issues.add(new LoadIssue(LoadIssue.Kind.LITERAL_INVALID, line, key.lexicalForm(), "", f.count, detail));
        });
        issues.sort(Comparator.comparingInt((LoadIssue i) -> i.line() == 0 ? Integer.MAX_VALUE : i.line())
                .thenComparing(LoadIssue::original));
        return issues;
    }

    private static String shortName(String datatype) {
        return datatype.startsWith(XSD.NS) ? "xsd:" + datatype.substring(XSD.NS.length()) : "<" + datatype + ">";
    }

    private static int lineOf(String text, int[] lineStarts, String value) {
        if (text == null || value.isEmpty()) return 0;
        int at = text.indexOf(value);
        return at < 0 ? 0 : IriRepair.lineOf(lineStarts, at);
    }
}
