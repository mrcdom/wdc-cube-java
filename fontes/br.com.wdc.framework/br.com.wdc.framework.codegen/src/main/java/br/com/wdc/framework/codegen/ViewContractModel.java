package br.com.wdc.framework.codegen;

import java.lang.reflect.Field;
import java.lang.reflect.GenericArrayType;
import java.lang.reflect.Modifier;
import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.TypeVariable;
import java.lang.reflect.WildcardType;
import java.math.BigDecimal;
import java.math.BigInteger;
import java.time.temporal.Temporal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import br.com.wdc.framework.commons.lang.SortTerm;
import br.com.wdc.framework.cube.ChosenFile;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.Download;
import br.com.wdc.framework.cube.Event;
import br.com.wdc.framework.cube.EventOf;
import br.com.wdc.framework.cube.EventOf2;
import br.com.wdc.framework.cube.EventOf3;
import br.com.wdc.framework.cube.MarkedField;
import br.com.wdc.framework.cube.PresenterBase;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.ScopesProp;
import br.com.wdc.framework.cube.ScopeEvent;

/**
 * What the remote clients see of the scopes, as the wire carries it ({@code ScopeSerializer}): each scope's fields with
 * their types, its events with the types of their values, and the structures those types name.
 */
public final class ViewContractModel {

    /** A type as the wire carries it. */
    public sealed interface WireType {
    }

    /** A value of one of the JSON scalar kinds; numbers keep the Java kind, for the clients that type them. */
    public record Scalar(Kind kind) implements WireType {
    }

    /**
     * The kinds of scalar. {@code DATE}, {@code DATE_TIME} and {@code TIME} go as an ISO text with its seconds
     * ({@code IsoText}): a branded string in TypeScript and Dart, a {@code String} in Java.
     */
    public enum Kind {
        BOOLEAN, INT, LONG, DOUBLE, STRING, DATE, DATE_TIME, TIME
    }

    /** A JSON array. */
    public record ListOf(WireType item) implements WireType {
    }

    /** A JSON object with free keys. */
    public record MapOf(WireType value) implements WireType {
    }

    /** A JSON object of a known structure, by the name of its Java class ({@link Class#getName()}). */
    public record StructRef(String javaName) implements WireType {
    }

    /** A text that names a constant of a known enum, by the name of its Java class. */
    public record EnumRef(String javaName) implements WireType {
    }

    /**
     * A term of a list's order ({@code SortTerm}) over a known enum: {@code {"field": "NAME", "descending": true}} in a
     * scope, {@code NAME:desc} in an event.
     */
    public record SortOf(EnumRef field) implements WireType {
    }

    /**
     * A file the user chose ({@code ChosenFile}), of the client's own kind (a browser's {@code File}, a path): an event
     * value only; the client's bridge keeps the file, and the event sends what the bridge tells of it.
     */
    public record FileRef() implements WireType {
    }

    /** What the wire cannot tell. */
    public record Unknown() implements WireType {
    }

    /**
     * One field as it goes out: its name on the wire ({@code contentViewId} for a scope), its type, whether it is always
     * there (a primitive), and its doc.
     */
    public record WireField(String name, WireType type, boolean always, String doc) {
    }

    /** One value an event sends: its form data name, the name of the sender's parameter, its type, ciphered or not. */
    public record WireParam(String name, String argument, WireType type, boolean ciphered) {
    }

    /** A structure the scopes carry: a record or a class with public fields. */
    public record Struct(Class<?> type, String doc, List<WireField> fields) {

        /** Its simple name, which the clients give it. */
        public String name() {
            return type.getSimpleName();
        }
    }

    /** An enum the scopes carry: its constants in their order, each by the name the wire carries. */
    public record EnumType(Class<?> type, String doc, List<Constant> constants) {

        /** Its simple name, which the clients give it. */
        public String name() {
            return type.getSimpleName();
        }
    }

    /** One constant of an enum: its name ({@link Enum#name()}, what the wire carries) and its doc. */
    public record Constant(String name, String doc) {
    }

    private final SourceDocs docs;

    /** The structures met, by the name of their Java class, in the order met. */
    final Map<String, Struct> structs = new LinkedHashMap<>();

    private final Map<String, Type> structTypes = new HashMap<>();

    /** The enums met, by the name of their Java class, in the order met. */
    final Map<String, EnumType> enums = new LinkedHashMap<>();

    /** What the type variables of the framework's generic scopes stand for in this application. */
    private final Map<TypeVariable<?>, Type> scopeTypes = new HashMap<>();

    /** The scope's field whose type is being read, for a message. */
    private String reading;

    ViewContractModel(SourceDocs docs) {
        this.docs = docs;
    }

    /** {@code variable}, a type variable of a generic scope, stands for {@code type} in this application. */
    void bind(TypeVariable<?> variable, Type type) {
        scopeTypes.put(variable, type);
    }

    String docOf(Class<?> type) {
        return docs.ofClass(type);
    }

    String docOf(Class<?> type, String field) {
        return docs.ofField(type, field);
    }

    // :: Scope fields

    /** The fields of the scope the wire carries, in the order of the class (the superclasses' first). */
    List<WireField> stateOf(Class<? extends Scope> scopeClass) {
        var chain = new ArrayList<Class<?>>();
        for (Class<?> t = scopeClass; t != Scope.class && t != null; t = t.getSuperclass()) {
            chain.add(0, t);
        }
        var out = new ArrayList<WireField>();
        for (var type : chain) {
            for (Field field : type.getDeclaredFields()) {
                int modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers) || !Modifier.isPublic(modifiers)
                        || isEventOrAction(field.getType())) {
                    continue;
                }
                if (!Prop.class.isAssignableFrom(field.getType())) {
                    throw new IllegalStateException(type.getSimpleName() + "." + field.getName()
                            + " is no prop: what a scope shows its view is a prop (prop(name), field(...), scopes(name))");
                }
                this.reading = type.getSimpleName() + "." + field.getName();
                out.add(wireField(type, field));
                if (MarkedField.class.isAssignableFrom(field.getType())) {
                    out.add(markOf(type, field));
                }
            }
        }
        var names = new HashSet<String>();
        for (var wire : out) {
            if (!names.add(wire.name())) {
                throw new IllegalStateException(scopeClass.getSimpleName() + "." + wire.name()
                        + " goes on the wire twice: a field's mark is named after it (\"<field>Error\")");
            }
        }
        return out;
    }

    /** A marked field's mark, {@code MarkedField<T, M>} → {@code "<field>Error"} of type {@code M}. */
    private WireField markOf(Class<?> owner, Field field) {
        if (!(field.getGenericType() instanceof ParameterizedType marked)) {
            throw new IllegalStateException(owner.getSimpleName() + "." + field.getName()
                    + ": a marked field declares the type of its mark (MarkedField<T, M>)");
        }
        var doc = "What is wrong with " + field.getName() + ", none when nothing is.";
        return new WireField(field.getName() + "Error", wireType(marked.getActualTypeArguments()[1], scopeTypes), false,
                doc);
    }

    private WireField wireField(Class<?> owner, Field field) {
        var doc = docOf(owner, field.getName());
        if (ScopesProp.class.isAssignableFrom(field.getType())) {
            return new WireField(field.getName() + "ViewIds", new ListOf(new Scalar(Kind.STRING)), false, doc);
        }
        Type type = field.getGenericType();
        if (Prop.class.isAssignableFrom(field.getType())) {
            type = propValueType(type);
        }
        var raw = rawOf(type);
        if (raw != null && Scope.class.isAssignableFrom(raw)) {
            return new WireField(field.getName() + "ViewId", new Scalar(Kind.STRING), false, doc);
        }
        if (raw != null && Collection.class.isAssignableFrom(raw) && type instanceof ParameterizedType list) {
            var item = rawOf(list.getActualTypeArguments()[0]);
            if (item != null && Scope.class.isAssignableFrom(item)) {
                throw new IllegalStateException(owner.getSimpleName() + "." + field.getName()
                        + " holds scopes in a list: declare it with scopes()");
            }
        }
        boolean always = field.getType() == boolean.class || field.getType().isPrimitive();
        return new WireField(field.getName(), wireType(type, scopeTypes), always, doc);
    }

    /** The type of the value a prop field holds: {@code Prop<T>} → {@code T}, through subclasses ({@code ErrorProp}). */
    private static Type propValueType(Type fieldType) {
        Type current = fieldType;
        Map<TypeVariable<?>, Type> env = new HashMap<>();
        while (current != null) {
            var raw = rawOf(current);
            if (current instanceof ParameterizedType parameterized) {
                var vars = raw.getTypeParameters();
                var args = parameterized.getActualTypeArguments();
                var next = new HashMap<TypeVariable<?>, Type>();
                for (int i = 0; i < vars.length; i++) {
                    next.put(vars[i], substitute(args[i], env));
                }
                env = next;
            }
            if (raw == Prop.class) {
                return env.getOrDefault(Prop.class.getTypeParameters()[0], Object.class);
            }
            if (raw == null) {
                return Object.class;
            }
            current = raw.getGenericSuperclass();
        }
        return Object.class;
    }

    private static Type substitute(Type type, Map<TypeVariable<?>, Type> env) {
        if (type instanceof TypeVariable<?> variable && env.containsKey(variable)) {
            return env.get(variable);
        }
        if (type instanceof ParameterizedType parameterized) {
            var args = parameterized.getActualTypeArguments();
            var resolved = new Type[args.length];
            for (int i = 0; i < args.length; i++) {
                resolved[i] = substitute(args[i], env);
            }
            return new Resolved((Class<?>) parameterized.getRawType(), resolved);
        }
        return type;
    }

    /** A parameterized type with its arguments resolved. */
    private record Resolved(Class<?> raw, Type[] args) implements ParameterizedType {

        @Override
        public Type[] getActualTypeArguments() {
            return args.clone();
        }

        @Override
        public Type getRawType() {
            return raw;
        }

        @Override
        public Type getOwnerType() {
            return null;
        }
    }

    static Class<?> rawOf(Type type) {
        if (type instanceof Class<?> c) {
            return c;
        }
        if (type instanceof ParameterizedType p) {
            return (Class<?>) p.getRawType();
        }
        if (type instanceof WildcardType w && w.getUpperBounds().length == 1) {
            return rawOf(w.getUpperBounds()[0]);
        }
        return null;
    }

    private static boolean isEventOrAction(Class<?> type) {
        return ScopeEvent.class.isAssignableFrom(type) || type.getPackageName().equals("br.com.wdc.framework.cube")
                && type.getSimpleName().startsWith("Action");
    }

    // :: Types

    /** The wire type of a Java type; {@code env} binds the type variables of the structure being read. */
    WireType wireType(Type type, Map<TypeVariable<?>, Type> env) {
        if (type instanceof TypeVariable<?> variable) {
            var bound = env.get(variable);
            return bound != null ? wireType(bound, Map.of()) : new Unknown();
        }
        if (type instanceof GenericArrayType array) {
            return new ListOf(wireType(array.getGenericComponentType(), env));
        }
        var raw = rawOf(type);
        if (raw == null || raw == Object.class) {
            return new Unknown();
        }
        if (raw == boolean.class || raw == Boolean.class) {
            return new Scalar(Kind.BOOLEAN);
        }
        if (raw == int.class || raw == Integer.class || raw == short.class || raw == Short.class
                || raw == byte.class || raw == Byte.class) {
            return new Scalar(Kind.INT);
        }
        if (raw == long.class || raw == Long.class || raw == BigInteger.class) {
            return new Scalar(Kind.LONG);
        }
        if (raw == double.class || raw == Double.class || raw == float.class || raw == Float.class
                || raw == BigDecimal.class || Number.class.isAssignableFrom(raw)) {
            return new Scalar(Kind.DOUBLE);
        }
        if (raw.isEnum()) {
            return enumOf(raw);
        }
        if (raw == java.time.LocalDate.class) {
            return new Scalar(Kind.DATE);
        }
        if (raw == java.time.LocalDateTime.class) {
            return new Scalar(Kind.DATE_TIME);
        }
        if (raw == java.time.LocalTime.class) {
            return new Scalar(Kind.TIME);
        }
        if (raw == String.class || raw == char.class || raw == Character.class
                || Date.class.isAssignableFrom(raw) || Temporal.class.isAssignableFrom(raw)) {
            return new Scalar(Kind.STRING);
        }
        if (raw.isArray()) {
            return new ListOf(wireType(raw.getComponentType(), env));
        }
        if (Collection.class.isAssignableFrom(raw)) {
            return new ListOf(type instanceof ParameterizedType p ? wireType(p.getActualTypeArguments()[0], env)
                    : new Unknown());
        }
        if (Map.class.isAssignableFrom(raw)) {
            return new MapOf(type instanceof ParameterizedType p ? wireType(p.getActualTypeArguments()[1], env)
                    : new Unknown());
        }
        if (raw == ChosenFile.class) {
            return new FileRef();
        }
        if (raw == SortTerm.class) {
            var field = type instanceof ParameterizedType p ? substitute(p.getActualTypeArguments()[0], env) : null;
            var fieldRaw = field == null ? null : rawOf(field);
            if (fieldRaw == null || !fieldRaw.isEnum()) {
                throw new IllegalStateException("A SortTerm goes out over an enum of its fields: " + type.getTypeName());
            }
            return new SortOf((EnumRef) enumOf(fieldRaw));
        }
        if (raw == Download.class) {
            return download();
        }
        if (PresenterBase.class.isAssignableFrom(raw) || CubeApplication.class.isAssignableFrom(raw)
                || Scope.class.isAssignableFrom(raw)) {
            throw new IllegalStateException(this.reading + " would send a " + raw.getSimpleName() + " to the client, "
                    + (Scope.class.isAssignableFrom(raw)
                            ? "a scope inside a value: a scope goes in a prop of its own, a list of them in scopes()"
                            : "which is no data: what a presenter keeps for itself is a field of the presenter, "
                                    + "state(name)"));
        }
        return struct(type, raw, env);
    }

    /** An enum goes out by the names of its constants ({@code ScopeSerializer} writes {@link Enum#name()}). */
    private WireType enumOf(Class<?> type) {
        var name = type.getName();
        if (!enums.containsKey(name)) {
            var constants = new ArrayList<Constant>();
            for (var constant : type.getEnumConstants()) {
                var constantName = ((Enum<?>) constant).name();
                constants.add(new Constant(constantName, docs.ofConstant(type, constantName)));
            }
            enums.put(name, new EnumType(type, docOf(type), List.copyOf(constants)));
        }
        return new EnumRef(name);
    }

    /** A download goes out as what the client fetches it by: its name, its type, its address, and whether inline. */
    private WireType download() {
        var name = Download.class.getName();
        if (!structs.containsKey(name)) {
            structTypes.put(name, Download.class);
            structs.put(name, new Struct(Download.class, docOf(Download.class), List.of(
                    new WireField("name", new Scalar(Kind.STRING), false, "The name the file is saved under."),
                    new WireField("type", new Scalar(Kind.STRING), false, "Its media type."),
                    new WireField("url", new Scalar(Kind.STRING), false,
                            "Its address, relative to the session's dispatcher address; good for a while."),
                    new WireField("inline", new Scalar(Kind.BOOLEAN), false,
                            "To open rather than save; absent when false."))));
        }
        return new StructRef(name);
    }

    private WireType struct(Type type, Class<?> raw, Map<TypeVariable<?>, Type> outer) {
        var bindings = new HashMap<TypeVariable<?>, Type>();
        var resolved = type;
        if (type instanceof ParameterizedType parameterized) {
            var vars = raw.getTypeParameters();
            var args = parameterized.getActualTypeArguments();
            var concrete = new Type[args.length];
            for (int i = 0; i < vars.length; i++) {
                concrete[i] = substitute(args[i], outer);
                bindings.put(vars[i], concrete[i]);
            }
            resolved = new Resolved(raw, concrete);
        }
        var name = raw.getName();
        var known = structTypes.get(name);
        if (known != null) {
            if (!sameType(known, resolved)) {
                throw new IllegalStateException("The structure " + name + " goes out as two types (" + known.getTypeName()
                        + ", " + resolved.getTypeName() + "): the contract gives each class one type");
            }
            return new StructRef(name);
        }
        structTypes.put(name, resolved);
        structs.put(name, null); // taken, so a structure that refers to itself ends
        var fields = new ArrayList<WireField>();
        if (raw.isRecord()) {
            for (var component : raw.getRecordComponents()) {
                fields.add(new WireField(component.getName(), wireType(component.getGenericType(), bindings),
                        component.getType().isPrimitive(), docOf(raw, component.getName())));
            }
        } else {
            for (Field field : raw.getFields()) {
                int modifiers = field.getModifiers();
                if (Modifier.isStatic(modifiers) || Modifier.isTransient(modifiers)) {
                    continue;
                }
                fields.add(new WireField(field.getName(), wireType(field.getGenericType(), bindings),
                        field.getType().isPrimitive(), docOf(field.getDeclaringClass(), field.getName())));
            }
        }
        structs.put(name, new Struct(raw, docOf(raw), List.copyOf(fields)));
        return new StructRef(name);
    }

    private static boolean sameType(Type a, Type b) {
        if (a instanceof ParameterizedType pa && b instanceof ParameterizedType pb) {
            if (pa.getRawType() != pb.getRawType()) {
                return false;
            }
            var x = pa.getActualTypeArguments();
            var y = pb.getActualTypeArguments();
            for (int i = 0; i < x.length; i++) {
                if (!sameType(x[i], y[i])) {
                    return false;
                }
            }
            return true;
        }
        return a.equals(b);
    }

    // :: Events

    /**
     * The values of the event held by the field, in order: the types come from the field's declared type
     * ({@code EventOf<Long>}), the names from the event.
     */
    List<WireParam> paramsOf(Field eventField, List<String> names, Set<String> ciphered) {
        var raw = eventField.getType();
        Type[] args = eventField.getGenericType() instanceof ParameterizedType p ? p.getActualTypeArguments()
                : new Type[0];
        int expected = raw == Event.class ? 0 : raw == EventOf.class ? 1 : raw == EventOf2.class ? 2
                : raw == EventOf3.class ? 3 : -1;
        if (expected != names.size() || args.length != expected) {
            throw new IllegalStateException(eventField + " sends " + names.size() + " values; its type says "
                    + expected);
        }
        this.reading = eventField.getDeclaringClass()
                .getSimpleName() + "." + eventField.getName();
        var out = new ArrayList<WireParam>();
        var arguments = new ArrayList<String>();
        for (int i = 0; i < names.size(); i++) {
            var name = names.get(i);
            var argument = argumentName(name, arguments);
            arguments.add(argument);
            out.add(new WireParam(name, argument, wireType(args[i], Map.of()), ciphered.contains(name)));
        }
        return out;
    }

    /** The value a field of a form writes ({@code FieldProp<T>} → {@code T}), under its form data name. */
    WireParam fieldParamOf(Field formField, String name, boolean ciphered) {
        this.reading = formField.getDeclaringClass()
                .getSimpleName() + "." + formField.getName();
        var type = wireType(propValueType(formField.getGenericType()), scopeTypes);
        // the writer keeps the view's state of the field with the value it sends: the same only for these
        if (!(type instanceof Scalar || type instanceof EnumRef)) {
            throw new IllegalStateException(formField.getDeclaringClass().getSimpleName() + "." + formField.getName()
                    + ": a form field holds a text, a number, a boolean, an enum, a day, a moment or a time");
        }
        return new WireParam(name, argumentName(name, List.of()), type, ciphered);
    }

    /** {@code p.productId} → {@code productId}; one already taken gets a number. */
    private static String argumentName(String formName, List<String> taken) {
        var dot = formName.lastIndexOf('.');
        var base = dot >= 0 ? formName.substring(dot + 1) : formName;
        var name = base;
        for (int n = 2; taken.contains(name); n++) {
            name = base + n;
        }
        return name;
    }
}
