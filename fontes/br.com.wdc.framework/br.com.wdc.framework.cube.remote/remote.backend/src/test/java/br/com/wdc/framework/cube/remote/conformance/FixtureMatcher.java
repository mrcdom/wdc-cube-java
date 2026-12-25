package br.com.wdc.framework.cube.remote.conformance;

import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;

/**
 * The matching rules of the conformance fixtures ({@code conformance/README.md}): partial objects, {@code $absent},
 * {@code $any}, {@code $string}, {@code $number}, {@code $capture:<name>} and {@code ${name}}, {@code scopes} by id and
 * {@code releasedViews} and {@code activeViews} as sets.
 */
public final class FixtureMatcher {

    private static final Pattern WHOLE = Pattern.compile("^\\$\\{([A-Za-z0-9_-]+)}$");
    private static final Pattern PART = Pattern.compile("\\$\\{([A-Za-z0-9_-]+)}");

    /** The values captured so far, by name. */
    private final Map<String, JsonElement> captured = new HashMap<>();

    /** {@code template} with every {@code ${name}} replaced — in values, keys and inside strings. */
    public JsonElement substitute(JsonElement template) {
        if (template.isJsonObject()) {
            var out = new JsonObject();
            for (var entry : template.getAsJsonObject().entrySet()) {
                out.add(this.substituteText(entry.getKey()), this.substitute(entry.getValue()));
            }
            return out;
        }
        if (template.isJsonArray()) {
            var out = new JsonArray();
            template.getAsJsonArray().forEach(item -> out.add(this.substitute(item)));
            return out;
        }
        if (template.isJsonPrimitive() && template.getAsJsonPrimitive().isString()) {
            var text = template.getAsString();
            var whole = WHOLE.matcher(text);
            if (whole.matches()) {
                return this.capturedValue(whole.group(1));
            }
            return new JsonPrimitive(this.substituteText(text));
        }
        return template;
    }

    private JsonElement capturedValue(String name) {
        var value = this.captured.get(name);
        if (value == null) {
            throw new AssertionError("${" + name + "} was never captured");
        }
        return value;
    }

    private String substituteText(String text) {
        var m = PART.matcher(text);
        var out = new StringBuilder();
        while (m.find()) {
            var value = this.capturedValue(m.group(1));
            m.appendReplacement(out, Matcher.quoteReplacement(value.isJsonPrimitive() ? value.getAsString()
                    : value.toString()));
        }
        m.appendTail(out);
        return out.toString();
    }

    /** Checks that {@code actual} matches {@code expected}; captures along the way. */
    public void match(JsonElement expected, JsonElement actual, String path) {
        if (expected.isJsonPrimitive() && expected.getAsJsonPrimitive().isString()) {
            var text = expected.getAsString();
            switch (text) {
                case "$absent" -> {
                    if (actual != null) {
                        throw new AssertionError(path + ": expected absent, was " + actual);
                    }
                }
                case "$any" -> {
                    if (actual == null) {
                        throw new AssertionError(path + ": expected a value, was absent");
                    }
                }
                case "$string" -> {
                    if (actual == null || !actual.isJsonPrimitive() || !actual.getAsJsonPrimitive().isString()) {
                        throw new AssertionError(path + ": expected a string, was " + actual);
                    }
                }
                case "$number" -> {
                    if (actual == null || !actual.isJsonPrimitive() || !actual.getAsJsonPrimitive().isNumber()) {
                        throw new AssertionError(path + ": expected a number, was " + actual);
                    }
                }
                default -> {
                    if (text.startsWith("$capture:")) {
                        if (actual == null) {
                            throw new AssertionError(path + ": expected a value to capture, was absent");
                        }
                        this.captured.put(text.substring("$capture:".length()), actual);
                    } else {
                        matchValue(this.substitute(expected), actual, path);
                    }
                }
            }
            return;
        }
        if (actual == null) {
            throw new AssertionError(path + ": expected " + expected + ", was absent");
        }
        if (expected.isJsonObject()) {
            if (!actual.isJsonObject()) {
                throw new AssertionError(path + ": expected an object, was " + actual);
            }
            for (var entry : expected.getAsJsonObject().entrySet()) {
                var name = this.substituteText(entry.getKey());
                var value = entry.getValue();
                var inner = actual.getAsJsonObject().get(name);
                if ("scopes".equals(name) && value.isJsonArray()) {
                    this.matchScopes(value.getAsJsonArray(), inner, path + ".scopes");
                } else if (("releasedViews".equals(name) || "activeViews".equals(name)) && value.isJsonArray()) {
                    this.matchSet(value.getAsJsonArray(), inner, path + "." + name);
                } else {
                    this.match(value, inner, path + "." + name);
                }
            }
        } else if (expected.isJsonArray()) {
            if (!actual.isJsonArray()) {
                throw new AssertionError(path + ": expected an array, was " + actual);
            }
            var e = expected.getAsJsonArray();
            var a = actual.getAsJsonArray();
            if (e.size() != a.size()) {
                throw new AssertionError(path + ": expected " + e.size() + " elements, was " + a.size() + ": " + a);
            }
            for (int i = 0; i < e.size(); i++) {
                this.match(e.get(i), a.get(i), path + "[" + i + "]");
            }
        } else {
            matchValue(expected, actual, path);
        }
    }

    private static void matchValue(JsonElement expected, JsonElement actual, String path) {
        if (actual == null) {
            throw new AssertionError(path + ": expected " + expected + ", was absent");
        }
        boolean same;
        if (expected.isJsonPrimitive() && expected.getAsJsonPrimitive().isNumber() && actual.isJsonPrimitive()
                && actual.getAsJsonPrimitive().isNumber()) {
            same = expected.getAsDouble() == actual.getAsDouble();
        } else {
            same = expected.equals(actual);
        }
        if (!same) {
            throw new AssertionError(path + ": expected " + expected + ", was " + actual);
        }
    }

    /** {@code scopes}: each expected scope against the actual one with the same id, and the same count. */
    private void matchScopes(JsonArray expected, JsonElement actual, String path) {
        if (actual == null || !actual.isJsonArray()) {
            throw new AssertionError(path + ": expected scopes, was " + actual);
        }
        var byId = new LinkedHashMap<String, JsonElement>();
        for (var scope : actual.getAsJsonArray()) {
            byId.put(scope.getAsJsonObject().get("#").getAsString(), scope);
        }
        if (expected.size() != byId.size()) {
            throw new AssertionError(path + ": expected " + expected.size() + " scopes, was " + byId.size() + ": "
                    + byId.keySet());
        }
        for (var scope : expected) {
            var id = this.substitute(scope.getAsJsonObject().get("#")).getAsString();
            var found = byId.get(id);
            if (found == null) {
                throw new AssertionError(path + ": no scope " + id + " among " + byId.keySet());
            }
            this.match(scope, found, path + "[" + id + "]");
        }
    }

    private void matchSet(JsonArray expected, JsonElement actual, String path) {
        if (actual == null || !actual.isJsonArray()) {
            throw new AssertionError(path + ": expected an array, was " + actual);
        }
        var want = new HashSet<JsonElement>();
        expected.forEach(item -> want.add(this.substitute(item)));
        var got = new HashSet<JsonElement>();
        actual.getAsJsonArray().forEach(got::add);
        if (!want.equals(got)) {
            throw new AssertionError(path + ": expected " + want + ", was " + got);
        }
    }
}
