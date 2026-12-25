package br.com.wdc.framework.cube.remote.bridge.teavm;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Matches what a fixture expects against what happened (conformance/README.md, "Matching"): an object matches when
 * each of its fields does, {@code "$absent"}, {@code "$any"}, {@code "$string"}, {@code "$number"},
 * {@code "$capture:<name>"} and {@code ${<name>}}; arrays element by element, {@code scopes} by {@code #} and
 * {@code releasedViews} and {@code activeViews} as sets.
 */
final class FixtureMatcher {

    private static final Pattern REFERENCE = Pattern.compile("\\$\\{([^}]+)}");

    private final Map<String, Object> captures = new HashMap<>();

    void match(Object expected, Object actual, String path) {
        if (expected instanceof String text) {
            if (text.equals("$any")) {
                return;
            }
            if (text.equals("$string")) {
                require(actual instanceof String, path, "a string", actual);
                return;
            }
            if (text.equals("$number")) {
                require(actual instanceof Number, path, "a number", actual);
                return;
            }
            if (text.startsWith("$capture:")) {
                captures.put(text.substring("$capture:".length()), actual);
                return;
            }
            expected = substitute(text);
        }

        if (expected instanceof Map<?, ?> fields) {
            require(actual instanceof Map<?, ?>, path, "an object", actual);
            var object = (Map<?, ?>) actual;
            for (var entry : fields.entrySet()) {
                var name = (String) substitute(entry.getKey());
                var fieldPath = path + "." + name;
                if ("$absent".equals(entry.getValue())) {
                    require(!object.containsKey(name), fieldPath, "no field", object.get(name));
                    continue;
                }
                require(object.containsKey(name), fieldPath, entry.getValue(), "no field");
                match(entry.getValue(), object.get(name), fieldPath);
            }
            return;
        }

        if (expected instanceof List<?> items) {
            require(actual instanceof List<?>, path, "an array", actual);
            var list = (List<?>) actual;
            require(items.size() == list.size(), path, items.size() + " items", list);
            if (path.endsWith(".scopes")) {
                for (var item : items) {
                    var vsid = substitute(((Map<?, ?>) item).get("#"));
                    var same = list.stream().filter(it -> it instanceof Map<?, ?> m && vsid.equals(m.get("#"))).findFirst();
                    require(same.isPresent(), path, "a scope " + vsid, list);
                    match(item, same.get(), path + "[" + vsid + "]");
                }
            } else if (path.endsWith(".releasedViews") || path.endsWith(".activeViews")) {
                for (var item : items) {
                    require(list.contains(substitute(item)), path, item, list);
                }
            } else {
                for (int i = 0; i < items.size(); i++) {
                    match(items.get(i), list.get(i), path + "[" + i + "]");
                }
            }
            return;
        }

        if (expected instanceof Number number) {
            require(actual instanceof Number n && n.doubleValue() == number.doubleValue(), path, expected, actual);
            return;
        }

        require(expected == null ? actual == null : expected.equals(actual), path, expected, actual);
    }

    /** The value with each {@code ${<name>}} in it — in a value, a key, or inside a string — replaced. */
    Object substitute(Object value) {
        if (value instanceof String text) {
            var whole = REFERENCE.matcher(text);
            if (whole.matches()) {
                return captured(whole.group(1));
            }
            var references = REFERENCE.matcher(text);
            var result = new StringBuilder();
            while (references.find()) {
                references.appendReplacement(result, Matcher.quoteReplacement(String.valueOf(captured(references.group(1)))));
            }
            references.appendTail(result);
            return result.toString();
        }
        if (value instanceof Map<?, ?> map) {
            var result = new LinkedHashMap<String, Object>();
            map.forEach((key, item) -> result.put(String.valueOf(substitute(key)), substitute(item)));
            return result;
        }
        if (value instanceof List<?> list) {
            var result = new ArrayList<Object>();
            list.forEach(item -> result.add(substitute(item)));
            return result;
        }
        return value;
    }

    private Object captured(String name) {
        if (!captures.containsKey(name)) {
            throw new AssertionError("nothing captured as " + name);
        }
        return captures.get(name);
    }

    private static void require(boolean condition, String path, Object expected, Object actual) {
        if (!condition) {
            throw new AssertionError(path + ": expected " + expected + ", was " + actual);
        }
    }
}
