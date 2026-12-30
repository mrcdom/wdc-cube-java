package br.com.wdc.framework.jooq;

import java.util.Objects;
import java.util.function.Function;

/**
 * The getters and the conversions a list of columns often needs ({@link ChangedColumns}, {@link NewColumns}), each in
 * one line:
 *
 * <pre>{@code
 * columns.set(keyOf(Pet::breed, Breed::id), EN_PET.BREED_ID);        // a related key
 * columns.set(Pet::size, EN_PET.SIZE, orNull(Enum::name));             // a code, the null kept
 * columns.set(Pet::neutered, EN_PET.NEUTERED, v -> Boolean.TRUE.equals(v));   // a value for none: a plain lambda
 * }</pre>
 */
public final class Columns {

    private Columns() {
    }

    /**
     * A getter of a related entity's key: {@code key} of what {@code relation} gives, or {@code null} when it gives
     * none. It goes where the getter of a field goes, so its column is compared by the key, not by the related bean,
     * which has no {@code equals}; applied to a projection, it gives the key of the nested projection when the relation
     * is marked (a {@code PV} value), and {@code null} when it is not, so the projection still picks the column.
     */
    public static <E, R, K> Function<E, K> keyOf(Function<E, R> relation, Function<? super R, ? extends K> key) {
        Objects.requireNonNull(relation, "relation");
        Objects.requireNonNull(key, "key");
        return bean -> {
            var related = relation.apply(bean);
            return related == null ? null : key.apply(related);
        };
    }

    /**
     * A conversion that has nothing to say of the {@code null}: {@code convert} of a value, and {@code null} for none,
     * which leaves the column out of an insert and writes {@code NULL} in an update. A value for none is a plain lambda
     * ({@code v -> Boolean.TRUE.equals(v)}).
     */
    public static <V, C> Function<V, C> orNull(Function<? super V, ? extends C> convert) {
        Objects.requireNonNull(convert, "convert");
        return value -> value == null ? null : convert.apply(value);
    }
}
