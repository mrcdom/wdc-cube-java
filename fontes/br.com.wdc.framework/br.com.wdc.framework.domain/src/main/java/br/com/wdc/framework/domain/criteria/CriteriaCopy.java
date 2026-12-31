package br.com.wdc.framework.domain.criteria;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

/**
 * The copy behind {@link Criteria#without}. Each criteria's class is read by reflection once, the first time one of it
 * is copied: its constructor without arguments and its fields that are no criterion, as method handles kept with the
 * class. Every later copy only calls them.
 */
final class CriteriaCopy {

    /** How one class is copied: made by its constructor, then each of its other fields read from the source and set. */
    private record Copier(MethodHandle constructor, List<MethodHandle> getters, List<MethodHandle> setters) {

        static Copier of(Class<?> type) {
            try {
                var lookup = MethodHandles.lookup();
                var constructor = type.getDeclaredConstructor();
                constructor.setAccessible(true);
                var getters = new ArrayList<MethodHandle>();
                var setters = new ArrayList<MethodHandle>();
                for (Class<?> c = type; c != Object.class; c = c.getSuperclass()) {
                    for (var field : c.getDeclaredFields()) {
                        if (Modifier.isStatic(field.getModifiers()) || Criterion.class.isAssignableFrom(field.getType())) {
                            continue;
                        }
                        field.setAccessible(true);
                        getters.add(lookup.unreflectGetter(field));
                        setters.add(lookup.unreflectSetter(field));
                    }
                }
                return new Copier(lookup.unreflectConstructor(constructor), List.copyOf(getters), List.copyOf(setters));
            } catch (ReflectiveOperationException | RuntimeException e) {
                throw new IllegalArgumentException(
                        "cannot copy " + type.getName() + ": it needs a constructor without arguments", e);
            }
        }

        Object copy(Object source) throws Throwable {
            var copy = this.constructor.invoke();
            for (int i = 0; i < this.getters.size(); i++) {
                this.setters.get(i)
                        .invoke(copy, this.getters.get(i)
                                .invoke(source));
            }
            return copy;
        }
    }

    private static final ClassValue<Copier> COPIERS = new ClassValue<>() {
        @Override
        protected Copier computeValue(Class<?> type) {
            return Copier.of(type);
        }
    };

    private CriteriaCopy() {
        // NOOP
    }

    @SuppressWarnings({ "unchecked", "rawtypes" })
    static <C extends Criteria> C without(C criteria, String... names) {
        if (names.length == 0) {
            return criteria;
        }
        var left = Set.of(names);
        var own = new HashMap<String, Criterion<?, ?>>();
        for (var criterion : criteria.criterions()) {
            own.put(criterion.name(), criterion);
        }
        for (var name : left) {
            if (!own.containsKey(name)) {
                throw new IllegalArgumentException(
                        criteria.getClass().getSimpleName() + " has no field named " + name);
            }
        }

        var copier = COPIERS.get(criteria.getClass());
        C copy;
        try {
            copy = (C) copier.copy(criteria);
        } catch (RuntimeException | Error e) {
            throw e;
        } catch (Throwable e) {
            throw new IllegalStateException("cannot copy " + criteria.getClass().getName(), e);
        }

        for (var target : copy.criterions()) {
            var source = own.get(target.name());
            if (source == null || left.contains(target.name())) {
                continue;
            }
            for (var predicate : source.predicates()) {
                ((Criterion) target).restore(predicate.operator(), (List) predicate.values());
            }
            target.restoreDisjunctive(source.disjunctive());
        }
        return copy;
    }
}
