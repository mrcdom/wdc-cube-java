package br.com.wdc.framework.cube.remote;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.AccessibleObject;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

import br.com.wdc.framework.commons.lang.IsoText;
import br.com.wdc.framework.commons.serialization.ExtensibleObjectOutput;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.Download;
import br.com.wdc.framework.cube.PresenterBase;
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
 * <li>Only a scope's props go, each by the name it was declared with ({@link Scope#props()}, {@link Prop#name()}); the
 * scope's class is not read. The values a prop holds may be of any type below.</li>
 * <li>Supported field types: all Java primitives/wrappers, {@link String}, {@link Character},
 * dates, {@link Collection}, {@link Map}, Records, and POJOs with public fields.</li>
 * <li>Blank strings in direct fields are omitted.</li>
 * <li>A {@link Prop} is written as its value; a field's mark is a prop of its own, {@code "<field>Error"}.</li>
 * <li>A field holding a {@link Scope} (a presenter's below, a segment) is written as {@code "<name>ViewId": vsid}, the id
 * of the view that draws it.</li>
 * <li>A list of segments (rows), declared with {@code scopes(name)}, is written as {@code "<name>ViewIds": [vsid, ...]}, in order.</li>
 * <li>Numeric primitives and boolean primitives are always serialized.</li>
 * <li>A patch carries the props changed after the stamp it is written since ({@link Prop#changedAt()}). A field a patch carries that the whole scope would
 * omit (null, blank) goes as {@code null}: the client lets go of what it had.</li>
 * <li>A prop that holds what is no data (a presenter, the application, a scope inside a value), or a value that leads
 * back to itself, fails naming the prop ({@code "CustomerScope.tabs"}).</li>
 * </ul>
 */
public final class ScopeSerializer {

    /** The instance id of the view of a scope inside the one written, held by one of its fields. */
    @FunctionalInterface
    public interface ViewIds {

        String of(String name, Scope scope);
    }

    /** The key that marks a scope written as a patch: its fields are merged into what the client has. */
    public static final String PATCH = "~";

    private static final MethodHandles.Lookup LOOKUP = MethodHandles.lookup();

    /** Every getter is adapted once to this type, so a writing calls it exactly, with no adaptation per call. */
    private static final MethodType GETTER = MethodType.methodType(Object.class, Object.class);

    /** A record's component, or a structure's public field: its name and its getter. */
    private record Member(String name, MethodHandle getter) {
    }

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

    /** The values being written, each inside the one before: one met again inside itself never ends. */
    private final List<Object> open = new ArrayList<>();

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
    public void write(Scope scope, String instanceId) {
        write(scope, instanceId, -1);
    }

    /**
     * Writes the scope for a client that has it as it was at the stamp {@code since} ({@link Scope#stamp()}): a patch
     * with the props changed after it. A negative {@code since} writes the whole scope. Only props go: a public field
     * that is no prop (an event, an action) is the scope's, not the client's.
     *
     * @return the names of the props written; for a patch with none, nothing is written at all
     */
    public List<String> write(Scope scope, String instanceId, long since) {
        var props = new ArrayList<Prop<?>>();
        for (var prop : scope.props()) {
            if (since < 0 || prop.changedAt() > since) {
                props.add(prop);
            }
        }
        this.patch = since >= 0;
        var names = new ArrayList<String>(props.size());
        if (this.patch && props.isEmpty()) {
            return names;
        }

        json.beginObject();
        json.name("#").value(instanceId);
        if (this.patch) {
            json.name(PATCH).value(true);
        }
        for (var prop : props) {
            names.add(prop.name());
            writeProp(scope, prop);
        }
        json.endObject();
        return names;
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

    private void writeProp(Scope scope, Prop<?> prop) {
        var name = prop.name();
        Object value = prop.get();

        if (value == null) {
            writeRemoval(prop);
            return;
        }

        // A list of segments (rows): each row is a view of its own, referred to by id, in order
        if (prop instanceof ScopesProp<?>) {
            json.name(name + "ViewIds");
            json.beginArray();
            for (Object item : (Collection<?>) value) {
                var rowViewId = item instanceof Scope row ? viewIdOf.of(name, row) : null;
                if (rowViewId != null) {
                    json.value(rowViewId);
                }
            }
            json.endArray();
            return;
        }

        // A segment (a scope inside this one) is a view of its own: referred to by the id of that view
        if (value instanceof Scope segment) {
            var segmentViewId = viewIdOf.of(name, segment);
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

        json.name(name);
        try {
            writeValue(value);
        } catch (RuntimeException failed) {
            throw new IllegalStateException(scope.getClass()
                    .getSimpleName() + "." + name + " cannot be written: " + failed.getMessage(), failed);
        }
    }

    /** {@code value}, which holds others, is being written: refused inside itself. */
    private void enter(Object value) {
        for (var outer : this.open) {
            if (outer == value) {
                throw new IllegalStateException("a " + value.getClass()
                        .getSimpleName() + " leads back to itself");
            }
        }
        this.open.add(value);
    }

    private void leave() {
        this.open.remove(this.open.size() - 1);
    }

    /**
     * A prop with no value: the whole scope omits it; a patch tells the client to let go of what it had, under the name
     * the value went by: {@code "<name>ViewId"} for a prop that held a scope, its name for any other.
     */
    private void writeRemoval(Prop<?> prop) {
        if (!patch) {
            return;
        }
        var name = prop.name();
        if (prop instanceof ScopesProp<?>) {
            json.name(name + "ViewIds").nullValue();
            return;
        }
        json.name(prop.hasHeldAScope() ? name + "ViewId" : name).nullValue();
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

        if (value instanceof PresenterBase || value instanceof CubeApplication || value instanceof Scope) {
            throw new IllegalStateException("it holds a " + value.getClass()
                    .getSimpleName() + ", which is no data");
        }

        if (value instanceof Collection<?> coll) {
            enter(value);
            json.beginArray();
            for (Object item : coll) {
                writeValue(item);
            }
            json.endArray();
            leave();
            return;
        }

        if (value instanceof Map<?, ?> map) {
            enter(value);
            json.beginObject();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                json.name(String.valueOf(entry.getKey()));
                writeValue(entry.getValue());
            }
            json.endObject();
            leave();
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
        enter(value);
        json.beginObject();
        for (var member : members) {
            var item = read(member.getter(), value, value);
            if (item != null) {
                json.name(member.name());
                writeValue(item);
            }
        }
        json.endObject();
        leave();
    }
}
