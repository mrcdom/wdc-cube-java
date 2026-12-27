package br.com.wdc.framework.jooq;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

import org.jooq.tools.Convert;

/** One result of an aggregate: the group keys and the measures, by name, in their declared order. */
public final class AggregateRow {

    private final Map<String, Object> values;

    AggregateRow(Map<String, Object> values) {
        this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
    }

    /** The value of a group key or a measure; {@code null} for a null key, or a measure over no value. */
    public Object get(String name) {
        requireName(name);
        return values.get(name);
    }

    /** The value converted to the type ({@code Long}, {@code BigDecimal}, {@code String}, {@code LocalDate}…). */
    public <V> V get(String name, Class<V> type) {
        return Convert.convert(get(name), type);
    }

    /** The values by name. */
    public Map<String, Object> values() {
        return values;
    }

    private void requireName(String name) {
        if (!values.containsKey(name)) {
            throw new IllegalArgumentException("the aggregate has no key or measure named " + name);
        }
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof AggregateRow other && values.equals(other.values);
    }

    @Override
    public int hashCode() {
        return values.hashCode();
    }

    @Override
    public String toString() {
        return values.toString();
    }
}
