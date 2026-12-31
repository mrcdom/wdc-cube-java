package br.com.wdc.framework.cube.remote;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.AccessibleObject;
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
 * <li>Only a scope's props go: {@code transient} and {@code static} fields are skipped, and so is every field that is
 * no {@link Prop} (an event, an action). The values a prop holds may be of any type below.</li>
 * <li>Supported field types: all Java primitives/wrappers, {@link String}, {@link Character},
 * dates, {@link Collection}, {@link Map}, Records, and POJOs with public fields.</li>
 * <li>Blank strings in direct fields are omitted.</li>
 * <li>A {@link Prop} field is written as its value.</li>
 * <li>A field holding a {@link Scope} (a presenter's below, a segment) is written as {@code "<name>ViewId": vsid}, the id
 * of the view that draws it.</li>
 * <li>A list of segments (rows), declared with {@code scopes()}, is written as {@code "<name>ViewIds": [vsid, ...]}, in order.</li>
 * <li>Numeric primitives and boolean primitives are always serialized.</li>
 * <li>A patch carries the props changed after the stamp it is written since ({@link Prop#changedAt()}). A field a patch carries that the whole scope would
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

    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    /** Every getter is adapted once to this type, so a writing calls it exactly, with no adaptation per call. */
    private static final MethodType GETTER = MethodType.methodType(Object.class, Object.class);

    /**
     * A scope's prop, as its class declares it: read once per class ({@link #SCOPES}), so a writing only calls its
     * getter.
     */
    private record Slot(Field field, String name, MethodHandle getter, Kind kind) {
    }

    /** A record's component, or a structure's public field: its name and its getter. */
    private record Member(String name, MethodHandle getter) {
    }

    /** The props of each scope class, in the order its public fields come. */
    private static final ClassValue<List<Slot>> SCOPES = new ClassValue<>() {
        @Override
        protected List<Slot> computeValue(Class<?> type) {
            var slots = new ArrayList<Slot>();
            for (var field : type.getFields()) {
                if (Modifier.isTransient(field.getModifiers()) || Modifier.isStatic(field.getModifiers())
                        || !mayHoldAProp(field.getType())) {
                    continue;
                }
                slots.add(new Slot(field, field.getName(), getterOf(field), declaredKind(field)));
            }
            return List.copyOf(slots);
        }
    };

    /**
     * What each class of a value is written as: a record by its components, a structure by its public fields; none
     * (an empty list) by its text.
     */
    private static final ClassValue<List<Member>> VALUES = new ClassValue<>() {
        @Override
        protected List<Member> computeValue(Class<?> type) {
            var members = new ArrayList<Member>();
            if (type.isRecord()) {
                for (var component : type.getRecordComponents()) {
                    var accessor = component.getAccessor();
                    open(accessor);
                    try {
                        members.add(new Member(component.getName(), LOOKUP.unreflect(accessor)
                                .asType(GETTER)));
                    } catch (IllegalAccessException e) {
                        throw new IllegalStateException("cannot read " + type.getName() + "." + component.getName(), e);
                    }
                }
            } else {
                for (var field : type.getFields()) {
                    if (!Modifier.isTransient(field.getModifiers()) && !Modifier.isStatic(field.getModifiers())) {
                        members.add(new Member(field.getName(), getterOf(field)));
                    }
                }
            }
            return List.copyOf(members);
        }
    };


    private static boolean mayHoldAProp(Class<?> declared) {
        return Prop.class.isAssignableFrom(declared) || declared.isAssignableFrom(Prop.class);
    }

    private static MethodHandle getterOf(Field field) {
        open(field);
        try {
            return LOOKUP.unreflectGetter(field)
                    .asType(GETTER);
        } catch (IllegalAccessException e) {
            throw new IllegalStateException("cannot read " + field.getDeclaringClass()
                    .getName() + "." + field.getName(), e);
        }
    }

    /** A public member of a class that is not public itself is read too, where the platform lets it be. */
    private static void open(AccessibleObject member) {
        try {
            member.setAccessible(true);
        } catch (RuntimeException closed) {
            // a module's class it does not open: the getter is tried as it is
        }
    }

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
     * with the props changed after it. A negative {@code since} writes the whole scope. Only props go: a public field
     * that is no prop (an event, an action) is the scope's, not the client's.
     *
     * @return the fields written; for a patch with none, nothing is written at all
     */
    public List<Field> write(Object scope, String instanceId, long since) {
        var fields = new ArrayList<Field>();
        var slots = new ArrayList<Slot>();
        var values = new ArrayList<Object>();
        var marked = new ArrayList<Slot>();
        var marks = new ArrayList<Object>();
        for (var slot : SCOPES.get(scope.getClass())) {
            Object value = read(slot.getter(), scope, scope);
            // a field's mark goes beside it, as a prop of its own: "<field>Error"
            if (value instanceof MarkedField<?, ?> markedField
                    && (since < 0 || markedField.error.changedAt() > since)) {
                marked.add(slot);
                marks.add(markedField.error.get());
            }
            if (!(value instanceof Prop<?> prop) || since >= 0 && prop.changedAt() <= since)
                continue;

            fields.add(slot.field());
            slots.add(slot);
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
        for (int i = 0; i < slots.size(); i++) {
            writeField(slots.get(i), values.get(i));
        }
        for (int i = 0; i < marked.size(); i++) {
            writeMark(marked.get(i), marks.get(i));
        }
        json.endObject();
        return fields;
    }

    /** What {@code getter} reads of {@code owner}; a failure names what was being written. */
    private static Object read(MethodHandle getter, Object owner, Object written) {
        try {
            return (Object) getter.invokeExact(owner);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("Failed to serialize " + written.getClass()
                    .getSimpleName(), e);
        }
    }

    private void writeField(Slot slot, Object value) {
        var field = slot.field();
        var name = slot.name();
        Class<?> type = field.getType();

        // An observed field: what goes out is its value, with the same rules as a plain field of the value's type
        if (value instanceof Prop<?> prop) {
            value = prop.get();
            type = value != null ? value.getClass() : Object.class;
        }

        if (type == boolean.class) {
            json.name(name).value((boolean) value);
            return;
        }

        if (value == null) {
            writeRemoval(slot);
            return;
        }

        // A list of segments (rows): each row is a view of its own, referred to by id, in order
        if (slot.kind() == Kind.SEGMENT_LIST) {
            json.name(name + "ViewIds");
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
                json.name(name + "ViewId").value(segmentViewId);
            } else if (patch) {
                json.name(name + "ViewId").nullValue();
            }
            return;
        }

        if (value instanceof String s) {
            if (!s.isBlank()) {
                json.name(name).value(s);
            } else if (patch) {
                json.name(name).nullValue();
            }
            return;
        }

        if (type == int.class) {
            json.name(name).value((int) value);
            return;
        }
        if (type == long.class) {
            json.name(name).value((long) value);
            return;
        }
        if (type == double.class) {
            json.name(name).value((double) value);
            return;
        }
        if (type == float.class) {
            json.name(name).value((float) value);
            return;
        }
        if (type == short.class) {
            json.name(name).value((short) value);
            return;
        }
        if (type == byte.class) {
            json.name(name).value((byte) value);
            return;
        }
        if (type == char.class) {
            json.name(name).value(String.valueOf((char) value));
            return;
        }

        json.name(name);
        writeValue(value);
    }

    /** The mark of a {@link MarkedField}, {@code "<field>Error"}; none goes as a removal, only in a patch. */
    private void writeMark(Slot slot, Object mark) {
        var name = slot.name() + "Error";
        if (mark != null) {
            json.name(name);
            writeValue(mark);
        } else if (patch) {
            json.name(name).nullValue();
        }
    }

    /**
     * A field with no value: the whole scope omits it; a patch tells the client to let go of what it had, under the
     * name the value would have gone by. A field whose declared type does not tell whether it holds a scope gives up
     * every name it could have.
     */
    private void writeRemoval(Slot slot) {
        if (!patch) {
            return;
        }
        var name = slot.name();
        switch (slot.kind()) {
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

        var members = VALUES.get(value.getClass());
        if (!members.isEmpty()) {
            writeMembers(value, members);
            return;
        }

        json.value(value.toString());
    }

    /**
     * A record by its components, a structure by its public fields. A null one is left out: a structure goes whole and
     * replaces the one before, so a null in it says nothing.
     */
    private void writeMembers(Object value, List<Member> members) {
        json.beginObject();
        for (var member : members) {
            var item = read(member.getter(), value, value);
            if (item != null) {
                json.name(member.name());
                writeValue(item);
            }
        }
        json.endObject();
    }
}
