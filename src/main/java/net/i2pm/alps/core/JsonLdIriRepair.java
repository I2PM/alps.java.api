package net.i2pm.alps.core;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import net.i2pm.alps.api.LoadIssue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Finds and repairs invalid IRIs in JSON-LD text before it is parsed, with the same rules as {@link IriRepair}.
 * <p>
 * Touched: the values of {@code @id}, {@code @type}, {@code @base} and {@code @vocab}; object keys that are IRIs or
 * compact IRIs (contain a {@code :}, as all property keys in expanded JSON-LD do); and IRI mappings inside
 * {@code @context}. Never touched: {@code @value} and other literal values.
 */
final class JsonLdIriRepair {

    private static final Set<String> IRI_KEYWORDS = Set.of("@id", "@type", "@base", "@vocab");

    private static final Gson GSON = new GsonBuilder().disableHtmlEscaping().create();

    private JsonLdIriRepair() { }

    /**
     * Scans JSON-LD text for invalid IRIs.
     *
     * @param repair {@code true} to return repaired text and {@code IRI_REPAIRED} issues; {@code false} to leave the
     *               text unchanged and report {@code IRI_INVALID} issues (strict mode)
     * @throws IOException if the text is not JSON
     */
    static IriRepair.Result scan(String text, boolean repair) throws IOException {
        JsonElement root;
        try {
            root = JsonParser.parseString(text);
        } catch (JsonParseException e) {
            throw new IOException("Not a readable JSON_LD document: " + e.getMessage(), e);
        }
        Map<String, int[]> counts = new LinkedHashMap<>(); // original -> {occurrences}
        JsonElement repaired = walk(root, false, counts);

        LoadIssue.Kind kind = repair ? LoadIssue.Kind.IRI_REPAIRED : LoadIssue.Kind.IRI_INVALID;
        List<LoadIssue> issues = new ArrayList<>();
        Map<String, Integer> lines = counts.isEmpty() ? Map.of() : firstLines(text);
        counts.forEach((original, n) -> issues.add(new LoadIssue(kind, lines.getOrDefault(GSON.toJson(original), 0),
                original, IriRepair.encode(original), n[0])));
        String out = repair && !issues.isEmpty() ? GSON.toJson(repaired) : text;
        return new IriRepair.Result(out, issues);
    }

    /** Returns a repaired copy of {@code element}; {@code inContext} is true inside an {@code @context} object. */
    private static JsonElement walk(JsonElement element, boolean inContext, Map<String, int[]> counts) {
        if (element.isJsonArray()) {
            JsonArray copy = new JsonArray();
            for (JsonElement e : element.getAsJsonArray()) copy.add(walk(e, inContext, counts));
            return copy;
        }
        if (!element.isJsonObject()) return element;

        JsonObject copy = new JsonObject();
        for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
            String key = entry.getKey();
            JsonElement value = entry.getValue();
            JsonElement newValue;
            if (IRI_KEYWORDS.contains(key)) {
                newValue = repairStrings(value, counts);          // "@id": "...", "@type": ["...", ...]
            } else if (key.equals("@context")) {
                newValue = walk(value, true, counts);
            } else if (key.startsWith("@")) {
                newValue = value;                                 // @value, @language, @list content is walked below
                if (key.equals("@list") || key.equals("@set") || key.equals("@graph") || key.equals("@reverse")
                        || key.equals("@included") || key.equals("@nest")) {
                    newValue = walk(value, inContext, counts);
                }
            } else if (inContext && value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
                newValue = repairStrings(value, counts);          // "term": "http://..." mapping in a context
            } else {
                newValue = walk(value, inContext, counts);
            }
            String newKey = key.startsWith("@") || !key.contains(":") ? key : repairString(key, counts);
            put(copy, newKey, newValue);
        }
        return copy;
    }

    private static JsonElement repairStrings(JsonElement value, Map<String, int[]> counts) {
        if (value.isJsonPrimitive() && value.getAsJsonPrimitive().isString()) {
            return new JsonPrimitive(repairString(value.getAsString(), counts));
        }
        if (value.isJsonArray()) {
            JsonArray copy = new JsonArray();
            for (JsonElement e : value.getAsJsonArray()) copy.add(repairStrings(e, counts));
            return copy;
        }
        return value; // e.g. a nested node object under @id is not valid JSON-LD; leave it to the parser
    }

    private static String repairString(String iri, Map<String, int[]> counts) {
        String fixed = IriRepair.encode(iri);
        if (!fixed.equals(iri)) counts.computeIfAbsent(iri, k -> new int[1])[0]++;
        return fixed;
    }

    /** Adds a member; if a repaired key now equals an existing key, the values are merged instead of overwritten. */
    private static void put(JsonObject target, String key, JsonElement value) {
        JsonElement existing = target.get(key);
        if (existing == null) {
            target.add(key, value);
            return;
        }
        JsonArray merged = new JsonArray();
        addAll(merged, existing);
        addAll(merged, value);
        target.add(key, merged);
    }

    private static void addAll(JsonArray target, JsonElement value) {
        if (value.isJsonArray()) target.addAll(value.getAsJsonArray());
        else target.add(value);
    }

    /** The strings of the source as written, with their quotes, each with the line of its first occurrence. */
    private static Map<String, Integer> firstLines(String text) {
        Map<String, Integer> lines = new HashMap<>();
        int line = 1;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c == '\n') line++;
            if (c != '"') continue;
            int start = i;
            int startLine = line;
            for (i++; i < text.length() && text.charAt(i) != '"'; i++) {
                if (text.charAt(i) == '\\') i++;
                else if (text.charAt(i) == '\n') line++;
            }
            if (i < text.length()) lines.putIfAbsent(text.substring(start, i + 1), startLine);
        }
        return lines;
    }
}
