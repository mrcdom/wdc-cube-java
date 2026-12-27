package br.com.wdc.framework.domain.criteria;

import java.lang.reflect.Modifier;
import java.util.HashMap;
import java.util.List;
import java.util.Set;

/** The copy behind {@link Criteria#without}. */
final class CriteriaCopy {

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

        C copy;
        try {
            var constructor = criteria.getClass()
                    .getDeclaredConstructor();
            constructor.setAccessible(true);
            copy = (C) constructor.newInstance();
            for (Class<?> type = criteria.getClass(); type != Object.class; type = type.getSuperclass()) {
                for (var field : type.getDeclaredFields()) {
                    if (Modifier.isStatic(field.getModifiers()) || Criterion.class.isAssignableFrom(field.getType())) {
                        continue;
                    }
                    field.setAccessible(true);
                    field.set(copy, field.get(criteria));
                }
            }
        } catch (ReflectiveOperationException | RuntimeException e) {
            throw new IllegalArgumentException(
                    "cannot copy " + criteria.getClass().getName() + ": it needs a constructor without arguments", e);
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
