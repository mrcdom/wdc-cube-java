package br.com.wdc.framework.api.server;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A route of an action, as {@code /products/{productId}/image}: fixed segments and variable ones, which match any one
 * segment.
 */
public final class RoutePattern {

    private final String route;
    private final List<String> segments;
    private final int variables;

    public RoutePattern(String route) {
        if (route == null || !route.startsWith("/")) {
            throw new IllegalArgumentException("A route starts with /: " + route);
        }
        this.route = route;
        this.segments = split(route);
        this.variables = (int) segments.stream()
                .filter(RoutePattern::isVariable)
                .count();
    }

    /** The route, as declared. */
    public String route() {
        return route;
    }

    /** The names of the variable segments, in order. */
    public List<String> variableNames() {
        var names = new ArrayList<String>();
        for (var segment : segments) {
            if (isVariable(segment)) {
                names.add(segment.substring(1, segment.length() - 1));
            }
        }
        return names;
    }

    /** How many variable segments it has: of two routes that match, the one with fewer wins. */
    public int variables() {
        return variables;
    }

    /**
     * The values of the variable segments, when {@code path} (decoded segment by segment) matches; {@code null} when it
     * does not.
     */
    public Map<String, String> match(String path) {
        var parts = split(path);
        if (parts.size() != segments.size()) {
            return null;
        }
        var values = new LinkedHashMap<String, String>();
        for (int i = 0; i < parts.size(); i++) {
            var segment = segments.get(i);
            if (isVariable(segment)) {
                values.put(segment.substring(1, segment.length() - 1), parts.get(i));
            } else if (!segment.equals(parts.get(i))) {
                return null;
            }
        }
        return values;
    }

    private static boolean isVariable(String segment) {
        return segment.startsWith("{") && segment.endsWith("}");
    }

    private static List<String> split(String path) {
        var parts = new ArrayList<String>();
        for (var part : path.split("/")) {
            if (!part.isEmpty()) {
                parts.add(part);
            }
        }
        return parts;
    }

    @Override
    public String toString() {
        return route;
    }

}
