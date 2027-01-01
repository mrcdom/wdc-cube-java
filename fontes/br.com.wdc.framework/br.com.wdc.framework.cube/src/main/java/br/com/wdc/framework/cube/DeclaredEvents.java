package br.com.wdc.framework.cube;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The events a scope class declares, each with the field that holds it, for whoever generates the clients' side of the
 * contract: the scope is made (with no arguments) and each of its fields that holds an event it declared is read, once
 * per class. A JVM tool; a running application never needs it, since the scope keeps its own events. Reading them, it
 * refuses a prop declared under a name that is not its property's, and one no public field holds: the name is what the
 * prop goes to the client as. It refuses a {@code transient} one too, since the modifier keeps nothing from the client.
 */
public final class DeclaredEvents {

    /**
     * One declared event: the field that holds the action, its code, the names of its values, and the names of those the
     * client ciphers.
     */
    public record Declared(String field, int code, List<String> params, Set<String> ciphered, boolean silent) {
    }

    /**
     * One declared field of a form ({@link FieldProp}): the field that holds it, its form data name, whether the client
     * ciphers it, and, for a live one, the code of the event it goes as ({@code live}).
     */
    public record DeclaredField(String field, String name, boolean ciphered, boolean live, int code) {
    }

    private record Read(Map<Integer, Declared> events, List<DeclaredField> fields) {
    }

    private static final Map<Class<?>, Read> BY_CLASS = new ConcurrentHashMap<>();

    private DeclaredEvents() {
    }

    /**
     * The events the scope class declares, by code, in the order of its fields (the superclasses' first).
     *
     * @throws IllegalStateException if the scope cannot be made with no arguments, if a field holding an event is not
     *                               final, or if an event the scope declares is held by no field
     */
    public static Map<Integer, Declared> of(Class<? extends Scope> scopeClass) {
        return BY_CLASS.computeIfAbsent(scopeClass, DeclaredEvents::read).events();
    }

    /**
     * The fields of a form the scope class declares, in the order of its fields (the superclasses' first). A live
     * field's event is here, not among {@link #of the events}.
     *
     * @throws IllegalStateException as {@link #of}, and if a field holding a form field is not final
     */
    public static List<DeclaredField> fieldsOf(Class<? extends Scope> scopeClass) {
        return BY_CLASS.computeIfAbsent(scopeClass, DeclaredEvents::read).fields();
    }

    private static Read read(Class<?> scopeClass) {
        Scope scope;
        try {
            var constructor = scopeClass.getDeclaredConstructor();
            constructor.setAccessible(true);
            scope = (Scope) constructor.newInstance();
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException(scopeClass.getSimpleName() + " cannot be made with no arguments", e);
        }
        var fieldOf = new IdentityHashMap<ScopeEvent, String>();
        var formFieldOf = new IdentityHashMap<FieldProp<?>, String>();
        var propFieldOf = new IdentityHashMap<Prop<?>, Field>();
        for (var type = scopeClass; type != Scope.class && type != null; type = type.getSuperclass()) {
            for (Field field : type.getDeclaredFields()) {
                if (Modifier.isStatic(field.getModifiers())) {
                    continue;
                }
                field.setAccessible(true);
                Object value;
                try {
                    value = field.get(scope);
                } catch (IllegalAccessException e) {
                    throw new IllegalStateException("cannot read " + field, e);
                }
                if (value instanceof Prop<?> prop) {
                    propFieldOf.put(prop, field);
                }
                if (value instanceof ScopeEvent event) {
                    if (!Modifier.isFinal(field.getModifiers())) {
                        throw new IllegalStateException(scopeClass.getSimpleName() + "." + field.getName()
                                + " holds an event: declare it final");
                    }
                    fieldOf.put(event, field.getName());
                } else if (value instanceof FieldProp<?> formField) {
                    if (!Modifier.isFinal(field.getModifiers())) {
                        throw new IllegalStateException(scopeClass.getSimpleName() + "." + field.getName()
                                + " holds a form field: declare it final");
                    }
                    formFieldOf.put(formField, field.getName());
                }
            }
        }
        var out = new LinkedHashMap<Integer, Declared>();
        for (var event : scope.events()) {
            if (event instanceof FieldProp.FieldEvent) {
                continue;
            }
            var field = fieldOf.get(event);
            if (field == null) {
                throw new IllegalStateException(scopeClass.getSimpleName() + ": event code " + event.code()
                        + " is held by no field");
            }
            var ciphered = new LinkedHashSet<String>();
            for (var param : event.formParams()) {
                if (param.ciphered()) {
                    ciphered.add(param.name());
                }
            }
            out.put(event.code(), new Declared(field, event.code(), event.params(), Collections.unmodifiableSet(ciphered),
                    event.isSilent()));
        }
        var fields = new ArrayList<DeclaredField>();
        for (var formField : scope.fields()) {
            var field = formFieldOf.get(formField);
            if (field == null) {
                throw new IllegalStateException(scopeClass.getSimpleName() + ": the form field "
                        + formField.param().name() + " is held by no field");
            }
            if (!field.equals(formField.param().name())) {
                // the form data and the view's state hold it under one name; "p." names an event's parameter
                throw new IllegalStateException(scopeClass.getSimpleName() + "." + field + ": a form field goes in the "
                        + "form data under its own name, " + field + ", not " + formField.param().name());
            }
            fields.add(new DeclaredField(field, formField.param().name(), formField.param().ciphered(),
                    formField.isLive(), formField.code()));
        }
        checkPropNames(scopeClass, scope, propFieldOf);
        return new Read(Collections.unmodifiableMap(out), List.copyOf(fields));
    }

    /** Each prop the scope names is held by a public field of that name, a marked field's mark by its field. */
    private static void checkPropNames(Class<?> scopeClass, Scope scope, Map<Prop<?>, Field> propFieldOf) {
        var marks = Collections.newSetFromMap(new IdentityHashMap<Prop<?>, Boolean>());
        for (var formField : scope.fields()) {
            if (formField instanceof MarkedField<?, ?> marked) {
                marks.add(marked.error);
            }
        }
        for (var prop : scope.props()) {
            if (prop.name() == null || marks.contains(prop)) {
                continue;
            }
            var field = propFieldOf.get(prop);
            if (field == null) {
                throw new IllegalStateException(scopeClass.getSimpleName() + ": the prop " + prop.name()
                        + " is held by no field");
            }
            if (!field.getName().equals(prop.name())) {
                throw new IllegalStateException(scopeClass.getSimpleName() + "." + field.getName() + " is declared as \""
                        + prop.name() + "\": a prop is declared with its property's name, \"" + field.getName() + "\"");
            }
            if (Modifier.isTransient(field.getModifiers())) {
                throw new IllegalStateException(scopeClass.getSimpleName() + "." + field.getName()
                        + " is transient, and a scope's prop goes to the client all the same: what a presenter keeps "
                        + "for itself is a field of the presenter, state(\"" + field.getName() + "\")");
            }
            if (!Modifier.isPublic(field.getModifiers())) {
                throw new IllegalStateException(scopeClass.getSimpleName() + "." + field.getName()
                        + " is a prop, which goes to the client: declare it public");
            }
        }
    }
}
