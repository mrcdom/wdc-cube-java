package br.com.wdc.framework.cube;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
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
 * per class. A JVM tool; a running application never needs it, since the scope keeps its own events.
 */
public final class DeclaredEvents {

    /**
     * One declared event: the field that holds the action, its code, the names of its values, and the names of those the
     * client ciphers.
     */
    public record Declared(String field, int code, List<String> params, Set<String> ciphered, boolean silent) {
    }

    private static final Map<Class<?>, Map<Integer, Declared>> BY_CLASS = new ConcurrentHashMap<>();

    private DeclaredEvents() {
    }

    /**
     * The events the scope class declares, by code, in the order of its fields (the superclasses' first).
     *
     * @throws IllegalStateException if the scope cannot be made with no arguments, if a field holding an event is not
     *                               final, or if an event the scope declares is held by no field
     */
    public static Map<Integer, Declared> of(Class<? extends Scope> scopeClass) {
        return BY_CLASS.computeIfAbsent(scopeClass, DeclaredEvents::read);
    }

    private static Map<Integer, Declared> read(Class<?> scopeClass) {
        Scope scope;
        try {
            var constructor = scopeClass.getDeclaredConstructor();
            constructor.setAccessible(true);
            scope = (Scope) constructor.newInstance();
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalStateException(scopeClass.getSimpleName() + " cannot be made with no arguments", e);
        }
        var fieldOf = new IdentityHashMap<ScopeEvent, String>();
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
                if (value instanceof ScopeEvent event) {
                    if (!Modifier.isFinal(field.getModifiers())) {
                        throw new IllegalStateException(scopeClass.getSimpleName() + "." + field.getName()
                                + " holds an event: declare it final");
                    }
                    fieldOf.put(event, field.getName());
                }
            }
        }
        var out = new LinkedHashMap<Integer, Declared>();
        for (var event : scope.events()) {
            var field = fieldOf.get(event);
            if (field == null) {
                throw new IllegalStateException(scopeClass.getSimpleName() + " declares the event code "
                        + event.code() + " in no field");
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
        return Collections.unmodifiableMap(out);
    }
}
