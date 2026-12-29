package br.com.wdc.framework.cube.remote;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import br.com.wdc.framework.commons.lang.IsoText;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import br.com.wdc.framework.cube.Action;
import br.com.wdc.framework.cube.ActionOf;
import br.com.wdc.framework.cube.ActionOf2;
import br.com.wdc.framework.cube.ActionOf3;
import br.com.wdc.framework.cube.Download;
import br.com.wdc.framework.cube.MarkedField;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.ScopesProp;

/**
 * Command class that serializes a {@link Scope} to JSON: whole, or as a patch of what changed since the client last had
 * it.
 *
 * <p>
 * Each instance encapsulates the context of a single serialization execution.
 * </p>
 *
 * <ul>
 * <li>Injects {@code "#"} as the first field (instanceId of the view); a patch follows it with {@code "~": true}.</li>
 * <li>{@code transient} and {@code static} fields are skipped, and so are actions ({@code Action}, {@code ActionOf},
 * {@code ActionOf2}, {@code ActionOf3}).</li>
 * <li>Supported field types: all Java primitives/wrappers, {@link String}, {@link Character},
 * dates, {@link Collection}, {@link Map}, Records, and POJOs with public fields.</li>
 * <li>Blank strings in direct fields are omitted.</li>
 * <li>A {@link Prop} field is written as its value.</li>
 * <li>A field holding a {@link Scope} (a presenter's below, a segment) is written as {@code "<name>ViewId": vsid}, the id
 * of the view that draws it.</li>
 * <li>A list of segments (rows), declared with {@code scopes()}, is written as {@code "<name>ViewIds": [vsid, ...]}, in order.</li>
 * <li>Numeric primitives and boolean primitives are always serialized.</li>
 * <li>A patch carries the props changed after the stamp it is written since ({@link Prop#changedAt()}), and every field
 * that is not a prop (nothing tells when such a field changed). A field a patch carries that the whole scope would
 * omit (null, blank) goes as {@code null}: the client lets go of what it had.</li>
 * </ul>
 */
public final class ScopeSerializer {

    /** The instance id of the view of a scope inside the one written, held by one of its fields. */
    @FunctionalInterface
    public interface ViewIds {

        String of(Field field, Scope scope);
    }

    /** The key that marks a scope written as a patch: its fields are merged into what the client has. */
    public static final String PATCH = "~";

    private static final DateTimeFormatter DATE_TIME_FMT = DateTimeFormatter.ISO_OFFSET_DATE_TIME;
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ISO_LOCAL_DATE;
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ISO_LOCAL_TIME;

    private final ExtensibleObjectOutput json;

    private final ViewIds viewIdOf;

    /** The address of a download a scope offers; none: a download is written without one. */
    private Function<Download, String> downloadUrlOf = download -> null;

    /** Whether the scope being written goes as a patch. */
    private boolean patch;

    /**
     * @param viewIdOf the instance id of the view of a scope inside the one written (a segment, a row), and the field
     *            that holds it; the remote host makes the view on demand
     */
    public ScopeSerializer(ExtensibleObjectOutput json, ViewIds viewIdOf) {
        this.json = json;
        this.viewIdOf = viewIdOf;
    }

    /** Writes a {@link Download} with the address {@code urlOf} gives it. */
    public ScopeSerializer withDownloads(Function<Download, String> urlOf) {
        this.downloadUrlOf = urlOf;
        return this;
    }

    /** Writes the whole scope. */
    public void write(Object scope, String instanceId) {
        write(scope, instanceId, -1);
    }

    /**
     * Writes the scope for a client that has it as it was at the stamp {@code since} ({@link Scope#stamp()}): a patch
     * with the props changed after it and the fields that are not props. A negative {@code since} writes the whole
     * scope.
     *
     * @return the fields written; for a patch with none, nothing is written at all
     */
    public List<Field> write(Object scope, String instanceId, long since) {
        try {
            var fields = new ArrayList<Field>();
            var values = new ArrayList<Object>();
            var marked = new ArrayList<Field>();
            var marks = new ArrayList<Object>();
            for (Field field : scope.getClass().getFields()) {
                if (Modifier.isTransient(field.getModifiers()) || Modifier.isStatic(field.getModifiers()))
                    continue;

                Object value = field.get(scope);
                // a field's mark goes beside it, as a prop of its own: "<field>Error"
                if (value instanceof MarkedField<?, ?> markedField
                        && (since < 0 || markedField.error.changedAt() > since)) {
                    marked.add(field);
                    marks.add(markedField.error.get());
                }
                if (isAction(value) || since >= 0 && value instanceof Prop<?> prop && prop.changedAt() <= since)
                    continue;

                fields.add(field);
                values.add(value);
            }

            this.patch = since >= 0;
            if (this.patch && fields.isEmpty() && marked.isEmpty()) {
                return fields;
            }

            json.beginObject();
            json.name("#").value(instanceId);
            if (this.patch) {
                json.name(PATCH).value(true);
            }
            for (int i = 0; i < fields.size(); i++) {
                writeField(fields.get(i), values.get(i));
            }
            for (int i = 0; i < marked.size(); i++) {
                writeMark(marked.get(i), marks.get(i));
            }
            json.endObject();
            return fields;
        } catch (IllegalAccessException e) {
            throw new RuntimeException("Failed to serialize Scope: " + scope.getClass().getSimpleName(), e);
        }
    }

    /** Actions are the presenter's entry points, not data: the client fires them by event code. */
    private static boolean isAction(Object value) {
        return value instanceof Action || value instanceof ActionOf<?> || value instanceof ActionOf2<?, ?>
                || value instanceof ActionOf3<?, ?, ?>;
    }

    private void writeField(Field field, Object value) {
        Class<?> type = field.getType();

        // An observed field: what goes out is its value, with the same rules as a plain field of the value's type
        if (value instanceof Prop<?> prop) {
            value = prop.get();
            type = value != null ? value.getClass() : Object.class;
        }

        if (type == boolean.class) {
            json.name(field.getName()).value((boolean) value);
            return;
        }

        if (value == null) {
            writeRemoval(field);
            return;
        }

        // A list of segments (rows): each row is a view of its own, referred to by id, in order
        if (isSegmentList(field)) {
            json.name(field.getName() + "ViewIds");
            json.beginArray();
            for (Object item : (Collection<?>) value) {
                var rowViewId = item instanceof Scope row ? viewIdOf.of(field, row) : null;
                if (rowViewId != null) {
                    json.value(rowViewId);
                }
            }
            json.endArray();
            return;
        }

        // A segment (a scope inside this one) is a view of its own: referred to by the id of that view
        if (value instanceof Scope segment) {
            var segmentViewId = viewIdOf.of(field, segment);
            if (segmentViewId != null) {
                json.name(field.getName() + "ViewId").value(segmentViewId);
            } else if (patch) {
                json.name(field.getName() + "ViewId").nullValue();
            }
            return;
        }

        if (value instanceof String s) {
            if (!s.isBlank()) {
                json.name(field.getName()).value(s);
            } else if (patch) {
                json.name(field.getName()).nullValue();
            }
            return;
        }

        if (type == int.class) {
            json.name(field.getName()).value((int) value);
            return;
        }
        if (type == long.class) {
            json.name(field.getName()).value((long) value);
            return;
        }
        if (type == double.class) {
            json.name(field.getName()).value((double) value);
            return;
        }
        if (type == float.class) {
            json.name(field.getName()).value((float) value);
            return;
        }
        if (type == short.class) {
            json.name(field.getName()).value((short) value);
            return;
        }
        if (type == byte.class) {
            json.name(field.getName()).value((byte) value);
            return;
        }
        if (type == char.class) {
            json.name(field.getName()).value(String.valueOf((char) value));
            return;
        }

        json.name(field.getName());
        writeValue(value);
    }

    /**
     * A field with no value: the whole scope omits it; a patch tells the client to let go of what it had, under the
     * name the value would have gone by. A field whose declared type does not tell whether it holds a scope gives up
     * every name it could have.
     */
    /** The mark of a {@link MarkedField}, {@code "<field>Error"}; none goes as a removal, only in a patch. */
    private void writeMark(Field field, Object mark) {
        var name = field.getName() + "Error";
        if (mark != null) {
            json.name(name);
            writeValue(mark);
        } else if (patch) {
            json.name(name).nullValue();
        }
    }

    private void writeRemoval(Field field) {
        if (!patch) {
            return;
        }
        var name = field.getName();
        switch (declaredKind(field)) {
            case VALUE -> json.name(name).nullValue();
            case SEGMENT -> json.name(name + "ViewId").nullValue();
            case SEGMENT_LIST -> json.name(name + "ViewIds").nullValue();
            case VALUE_OR_SEGMENT -> {
                json.name(name).nullValue();
                json.name(name + "ViewId").nullValue();
            }
            case VALUE_OR_SEGMENT_LIST -> {
                json.name(name).nullValue();
                json.name(name + "ViewIds").nullValue();
            }
            case UNKNOWN -> {
                json.name(name).nullValue();
                json.name(name + "ViewId").nullValue();
                json.name(name + "ViewIds").nullValue();
            }
        }
    }

    private enum Kind {
        VALUE, SEGMENT, SEGMENT_LIST, VALUE_OR_SEGMENT, VALUE_OR_SEGMENT_LIST, UNKNOWN
    }

    /** What the field's declared type (a {@code Prop}'s, its type argument) says it holds. */
    private static Kind declaredKind(Field field) {
        if (isSegmentList(field)) {
            return Kind.SEGMENT_LIST;
        }
        Type type = field.getGenericType();
        if (type instanceof ParameterizedType prop && prop.getRawType() == Prop.class) {
            type = prop.getActualTypeArguments()[0];
        } else if (field.getType() == Prop.class) {
            return Kind.UNKNOWN; // a raw Prop
        }
        if (type instanceof Class<?> c) {
            if (Collection.class.isAssignableFrom(c)) {
                return Kind.VALUE_OR_SEGMENT_LIST;
            }
            return kindOf(c, Kind.SEGMENT, Kind.VALUE_OR_SEGMENT);
        }
        if (type instanceof ParameterizedType p && p.getRawType() instanceof Class<?> raw) {
            if (Collection.class.isAssignableFrom(raw)) {
                return p.getActualTypeArguments()[0] instanceof Class<?> element
                        ? kindOf(element, Kind.SEGMENT_LIST, Kind.VALUE_OR_SEGMENT_LIST)
                        : Kind.VALUE_OR_SEGMENT_LIST;
            }
            return kindOf(raw, Kind.SEGMENT, Kind.VALUE_OR_SEGMENT);
        }
        return Kind.UNKNOWN;
    }

    private static Kind kindOf(Class<?> c, Kind scope, Kind maybeScope) {
        if (Scope.class.isAssignableFrom(c)) {
            return scope;
        }
        return c.isAssignableFrom(Scope.class) ? maybeScope : Kind.VALUE;
    }

    /** Whether the field is a list of scopes, declared with {@code scopes()} ({@link ScopesProp}): rows. */
    private static boolean isSegmentList(Field field) {
        return ScopesProp.class.isAssignableFrom(field.getType());
    }

    private void writeValue(Object value) {
        if (value == null) {
            json.nullValue();
            return;
        }

        if (value instanceof Download download) {
            // {"name", "type", "url"}: the content goes by its address, never in the message
            json.beginObject();
            json.name("name").value(download.name());
            json.name("type").value(download.type());
            var url = this.downloadUrlOf.apply(download);
            if (url != null) {
                json.name("url").value(url);
            }
            if (download.isInline()) {
                json.name("inline").value(true);
            }
            json.endObject();
            return;
        }

        if (value instanceof Boolean b) {
            json.value(b);
            return;
        }

        if (value instanceof String s) {
            json.value(s);
            return;
        }

        if (value instanceof Character c) {
            json.value(String.valueOf(c));
            return;
        }

        if (value instanceof Enum<?> constant) {
            json.value(constant.name());
            return;
        }

        // a day, a moment and a time: one ISO text each, the seconds always written (IsoText)
        if (value instanceof java.time.LocalDate day) {
            json.value(IsoText.of(day));
            return;
        }
        if (value instanceof java.time.LocalDateTime moment) {
            json.value(IsoText.of(moment));
            return;
        }
        if (value instanceof java.time.LocalTime time) {
            json.value(IsoText.of(time));
            return;
        }
        if (value instanceof java.time.OffsetDateTime moment) {
            json.value(IsoText.of(moment));
            return;
        }

        if (value instanceof java.sql.Date sqlDate) {
            json.value(sqlDate.toLocalDate().format(DATE_FMT));
            return;
        }
        if (value instanceof java.sql.Time sqlTime) {
            json.value(sqlTime.toLocalTime().format(TIME_FMT));
            return;
        }
        if (value instanceof java.util.Date date) {
            json.value(date.toInstant().atOffset(ZoneOffset.UTC).format(DATE_TIME_FMT));
            return;
        }

        if (value instanceof Number n) {
            json.value(n);
            return;
        }

        if (value instanceof Collection<?> coll) {
            json.beginArray();
            for (Object item : coll) {
                writeValue(item);
            }
            json.endArray();
            return;
        }

        if (value instanceof Map<?, ?> map) {
            json.beginObject();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                json.name(String.valueOf(entry.getKey()));
                writeValue(entry.getValue());
            }
            json.endObject();
            return;
        }

        if (value.getClass().isRecord()) {
            writeRecord(value);
            return;
        }

        Field[] publicFields = value.getClass().getFields();
        if (publicFields.length > 0) {
            writePojo(value, publicFields);
            return;
        }

        json.value(value.toString());
    }

    private void writeRecord(Object rec) {
        try {
            json.beginObject();
            // a null component is left out, as a null field of a class: a structure goes whole and replaces the one
            // before, so a null in it says nothing
            for (var component : rec.getClass().getRecordComponents()) {
                var value = component.getAccessor().invoke(rec);
                if (value != null) {
                    json.name(component.getName());
                    writeValue(value);
                }
            }
            json.endObject();
        } catch (Exception e) {
            throw new RuntimeException("Failed to serialize record " + rec.getClass().getSimpleName(), e);
        }
    }

    private void writePojo(Object pojo, Field[] fields) {
        try {
            json.beginObject();
            for (Field field : fields) {
                if (!Modifier.isTransient(field.getModifiers()) && !Modifier.isStatic(field.getModifiers())) {
                    Object value = field.get(pojo);
                    if (value != null) {
                        json.name(field.getName());
                        writeValue(value);
                    }
                }
            }
            json.endObject();
        } catch (IllegalAccessException e) {
            throw new RuntimeException("Failed to serialize POJO " + pojo.getClass().getSimpleName(), e);
        }
    }
}
