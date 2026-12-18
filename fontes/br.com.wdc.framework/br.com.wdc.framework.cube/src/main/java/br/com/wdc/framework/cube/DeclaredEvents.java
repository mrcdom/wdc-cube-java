package br.com.wdc.framework.cube;

import java.lang.reflect.Field;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The events each scope class declares ({@link Event}), read once per class, and the check that a binding matches
 * its declaration. Where the runtime keeps no annotations (a JavaScript build), there is nothing to read and the
 * check is off: the declarations are checked wherever the presenters also run on a JVM, their tests included.
 */
public final class DeclaredEvents {

    /** One declared event: the field that holds the action, its code and the names of its values. */
    public record Declared(String field, int code, List<String> params) {
    }

    @Event(0)
    private static final Object PROBE = null;

    private static final boolean READABLE = readable();

    private static final Map<Class<?>, Map<Integer, Declared>> BY_CLASS = new ConcurrentHashMap<>();

    private DeclaredEvents() {
    }

    /** The events the scope class declares, by code, in the order of its fields (the superclasses' first). */
    public static Map<Integer, Declared> of(Class<? extends Scope> scopeClass) {
        return BY_CLASS.computeIfAbsent(scopeClass, DeclaredEvents::read);
    }

    /**
     * Fails unless the scope class declares the event code with these values, in this order.
     *
     * @throws IllegalStateException naming the scope, the code and what differs
     */
    static void check(Class<? extends Scope> scopeClass, int code, FormParam<?>... params) {
        if (!READABLE) {
            return;
        }
        var declared = of(scopeClass).get(code);
        var names = Arrays.stream(params).map(FormParam::name).toList();
        if (declared == null) {
            throw new IllegalStateException(scopeClass.getSimpleName() + " declares no @Event(" + code
                    + "): bind only the codes the scope declares");
        }
        if (!declared.params().equals(names)) {
            throw new IllegalStateException(scopeClass.getSimpleName() + "." + declared.field() + " declares @Event("
                    + code + ") with " + declared.params() + ", bound with " + names);
        }
    }

    private static Map<Integer, Declared> read(Class<?> scopeClass) {
        var out = new LinkedHashMap<Integer, Declared>();
        var superclass = scopeClass.getSuperclass();
        if (superclass != null && superclass != Scope.class && Scope.class.isAssignableFrom(superclass)) {
            out.putAll(read(superclass));
        }
        for (Field field : scopeClass.getDeclaredFields()) {
            var event = field.getAnnotation(Event.class);
            if (event == null) {
                continue;
            }
            var params = List.of(event.params());
            int arity = arityOf(field.getType());
            if (arity < 0) {
                throw new IllegalStateException(scopeClass.getSimpleName() + "." + field.getName()
                        + " is an @Event but not an Action, ActionOf or ActionOf2");
            }
            if (arity != params.size()) {
                throw new IllegalStateException(scopeClass.getSimpleName() + "." + field.getName() + " takes "
                        + arity + " values but its @Event names " + params);
            }
            var previous = out.put(event.value(), new Declared(field.getName(), event.value(), params));
            if (previous != null) {
                throw new IllegalStateException(scopeClass.getSimpleName() + " declares @Event(" + event.value()
                        + ") on both " + previous.field() + " and " + field.getName());
            }
        }
        return Collections.unmodifiableMap(out);
    }

    private static int arityOf(Class<?> type) {
        if (type == Action.class) {
            return 0;
        }
        if (type == ActionOf.class) {
            return 1;
        }
        if (type == ActionOf2.class) {
            return 2;
        }
        return -1;
    }

    private static boolean readable() {
        try {
            return DeclaredEvents.class.getDeclaredField("PROBE").getAnnotation(Event.class) != null;
        } catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
            return false;
        }
    }
}
