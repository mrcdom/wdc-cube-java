package br.com.wdc.store.view.remote.shell.cn1.util;

import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * Safe access to the fields of a JSON state (Map coming from the bridge) that the generated contract does not type (the
 * browser's scope), and the defaults of the values the generated {@code State} getters leave {@code null}.
 */
public final class Json {

    private Json() {
        // NOOP
    }

    public static String str(Map<String, Object> m, String key) {
        Object o = m != null ? m.get(key) : null;
        return o != null ? o.toString() : "";
    }

    public static int intOf(Map<String, Object> m, String key) {
        Object o = m != null ? m.get(key) : null;
        if (o instanceof Number) {
            return ((Number) o).intValue();
        }
        try {
            return o != null ? Integer.parseInt(o.toString()) : 0;
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    /** The text, or {@code ""} when there is none. */
    public static String text(String value) {
        return value != null ? value : "";
    }

    /** The number, or {@code 0} when there is none. */
    public static int intOf(Integer value) {
        return value != null ? value.intValue() : 0;
    }

    /** The number, or {@code 0} when there is none. */
    public static long longOf(Long value) {
        return value != null ? value.longValue() : 0L;
    }

    /** The number, or {@code 0} when there is none. */
    public static double doubleOf(Double value) {
        return value != null ? value.doubleValue() : 0.0;
    }

    /** Whether the flag is there and true. */
    public static boolean isTrue(Boolean value) {
        return value != null && value.booleanValue();
    }

    @SuppressWarnings("unchecked")
    public static List<Object> asList(Object o) {
        return o instanceof List ? (List<Object>) o : Collections.emptyList();
    }
}
