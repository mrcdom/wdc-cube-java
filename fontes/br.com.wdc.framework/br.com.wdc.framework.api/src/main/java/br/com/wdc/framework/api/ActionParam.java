package br.com.wdc.framework.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/**
 * A path or query parameter of an action, declared as a field of its contract ({@code path}, {@code query},
 * {@code queryList}). The contract writes the action's value into a request with it, and reads it back.
 *
 * @param <T> the type of its value: a list for a parameter sent once per value
 */
public abstract class ActionParam<T> {

    /** Where a parameter goes. */
    public enum Location {
        PATH, QUERY
    }

    private final String name;
    private final Location location;
    private final ParamType<?> type;
    private final String doc;
    private Number minimum;
    private Number maximum;
    private Integer maxItems;

    private ActionParam(String name, Location location, ParamType<?> type, String doc) {
        this.name = Objects.requireNonNull(name, "name");
        this.location = location;
        this.type = Objects.requireNonNull(type, "type");
        this.doc = doc;
    }

    /** The name, in the route ({@code {name}}) or in the query. */
    public String name() {
        return name;
    }

    /** Where it goes. */
    public Location location() {
        return location;
    }

    /** The type of its value, or of each of its values. */
    public ParamType<?> type() {
        return type;
    }

    /** What it is, for the API's description. */
    public String doc() {
        return doc;
    }

    /** Whether a request must have it: a path parameter must. */
    public abstract boolean isRequired();

    /** Whether it is sent once per value ({@code ?productId=1&productId=2}). */
    public boolean isMany() {
        return false;
    }

    /** The least value it takes, as the API's description writes it; {@code null} for none. */
    public String minimum() {
        return minimum == null ? null : String.valueOf(minimum);
    }

    /** The greatest value it takes, as the API's description writes it; {@code null} for none. */
    public String maximum() {
        return maximum == null ? null : String.valueOf(maximum);
    }

    /**
     * Takes no number under {@code least}: the API's description says so, and a request with one is refused with
     * {@code api.INVALID_INPUT}. Only for a parameter of a number type; while the contract declares its parameters. A
     * call in the process that skips the contract relies on the implementation's own checks.
     */
    /** The most values a list parameter takes; {@code null} when it has no bound. */
    public Integer maxItems() {
        return maxItems;
    }

    /** A list parameter takes at most {@code count} values; a request with more is refused. */
    public ActionParam<T> upTo(int count) {
        if (!isMany()) {
            throw new IllegalArgumentException(name + " is no list: it takes no count");
        }
        if (count < 1) {
            throw new IllegalArgumentException(name + " takes at least one value: " + count);
        }
        this.maxItems = count;
        return this;
    }

    public ActionParam<T> atLeast(Number least) {
        requireNumber();
        this.minimum = Objects.requireNonNull(least, "least");
        return this;
    }

    /** Takes no number over {@code most}: the API's description says so, and a request with one is refused. */
    public ActionParam<T> atMost(Number most) {
        requireNumber();
        this.maximum = Objects.requireNonNull(most, "most");
        return this;
    }

    private void requireNumber() {
        if (!"integer".equals(type.schemaType()) && !"number".equals(type.schemaType())) {
            throw new IllegalArgumentException(name + " is not a number: it takes no bounds");
        }
    }

    /**
     * {@code value} read, refused when out of its bounds. Compared as a {@code double}: a bound past 2^53 is not exact,
     * and bounds are for counts and sizes, not for ids.
     */
    final <V> V bounded(V value) {
        if (!(value instanceof Number number)) {
            return value;
        }
        if (minimum != null && number.doubleValue() < minimum.doubleValue()) {
            throw ActionRequest.invalid(name + " is at least " + minimum + ": " + value);
        }
        if (maximum != null && number.doubleValue() > maximum.doubleValue()) {
            throw ActionRequest.invalid(name + " is at most " + maximum + ": " + value);
        }
        return value;
    }

    abstract void write(ActionRequest request, T value);

    abstract T read(ActionRequest request);

    @Override
    public String toString() {
        return location.name().toLowerCase() + " " + name;
    }

    /** One value that a request must have: a path parameter. */
    static final class Single<T> extends ActionParam<T> {

        private final ParamType<T> parse;

        Single(String name, Location location, ParamType<T> type, String doc) {
            super(name, location, type, doc);
            this.parse = type;
        }

        @Override
        public boolean isRequired() {
            return true;
        }

        @Override
        void write(ActionRequest request, T value) {
            if (value == null) {
                throw ActionRequest.invalid(name() + " is required");
            }
            request.put(this, parse.format(value));
        }

        @Override
        T read(ActionRequest request) {
            var text = request.single(this);
            if (text == null) {
                throw ActionRequest.invalid(name() + " is required");
            }
            return bounded(parse.parse(name(), text));
        }
    }

    /** One value that may be absent: {@code null}. */
    static final class Optional<T> extends ActionParam<T> {

        private final ParamType<T> parse;

        Optional(String name, ParamType<T> type, String doc) {
            super(name, Location.QUERY, type, doc);
            this.parse = type;
        }

        @Override
        public boolean isRequired() {
            return false;
        }

        @Override
        void write(ActionRequest request, T value) {
            if (value != null) {
                request.put(this, parse.format(value));
            }
        }

        @Override
        T read(ActionRequest request) {
            var text = request.single(this);
            return text == null ? null : bounded(parse.parse(name(), text));
        }
    }

    /** A value sent once per element; none is an empty list, and a {@code null} element is not sent. */
    static final class Many<T> extends ActionParam<List<T>> {

        private final ParamType<T> parse;

        Many(String name, ParamType<T> type, String doc) {
            super(name, Location.QUERY, type, doc);
            this.parse = type;
        }

        @Override
        public boolean isRequired() {
            return false;
        }

        @Override
        public boolean isMany() {
            return true;
        }

        @Override
        void write(ActionRequest request, List<T> value) {
            if (value == null) {
                return;
            }
            for (var element : (Collection<T>) value) {
                if (element != null) {
                    request.put(this, parse.format(element));
                }
            }
        }

        @Override
        List<T> read(ActionRequest request) {
            var values = new ArrayList<T>();
            var texts = request.all(this);
            if (maxItems() != null && texts.size() > maxItems()) {
                throw ActionRequest.invalid(name() + " takes at most " + maxItems() + " values: " + texts.size());
            }
            for (var text : texts) {
                values.add(bounded(parse.parse(name(), text)));
            }
            return List.copyOf(values);
        }
    }

}
