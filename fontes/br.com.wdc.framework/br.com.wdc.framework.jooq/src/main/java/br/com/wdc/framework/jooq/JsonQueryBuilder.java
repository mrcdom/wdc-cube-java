package br.com.wdc.framework.jooq;

import java.io.IOException;
import java.io.StringReader;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.BiConsumer;
import java.util.function.BiFunction;
import java.util.function.Consumer;
import java.util.function.Function;
import java.util.function.Supplier;
import java.util.stream.Stream;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record1;
import org.jooq.SelectJoinStep;
import org.jooq.SelectQuery;
import org.jooq.SortField;
import org.jooq.Table;
import org.jooq.impl.DSL;

import com.google.gson.Strictness;
import com.google.gson.stream.JsonReader;
import com.google.gson.stream.JsonToken;

import br.com.wdc.framework.commons.function.ThrowingConsumer;
import br.com.wdc.framework.commons.util.HasCriteria;
import br.com.wdc.framework.commons.util.HasSlice;
import br.com.wdc.framework.domain.criteria.TextCriterion;
import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.framework.domain.pagination.Counted;
import br.com.wdc.framework.domain.repository.DistinctValues;
import br.com.wdc.framework.domain.repository.QueryAmbient;
import br.com.wdc.framework.domain.repository.RowCap;

/**
 * Declarative query builder for bean ↔ jOOQ table mapping with JSON projection.
 *
 * <p>
 * <b>Projection</b> support: a bean with non-null fields indicates which columns to include in the SELECT.
 * <b>Lazy</b> support: registration of child collections is deferred until the first execution.
 * Collections (1:N) via correlated subselect with a JSON array.
 * SELECTs only — no insert/update support.
 * </p>
 *
 * <p>
 * Typical usage (in the repository):
 *
 * <pre>{@code
 * private static final JsonQuery<User, TUser> QUERY =
 *     new JsonQueryBuilder<User, TUser>()
 *         .setAlias("u")
 *         .setBeanFactory(User::new)
 *         .setTableFactory(alias -> USER.as(alias))
 *         .addI64("id", u -> u.id, (u, v) -> u.id = v, t -> t.ID)
 *         .addStr("login", u -> u.login, (u, v) -> u.login = v, t -> t.LOGIN)
 *         .build();
 *
 * // Full projection:
 * User prj = QUERY.newProjectionBean();
 * List<User> list = QUERY.fetchToList(prj, (t, q) -> q.where(t.STATUS.eq("ACTIVE")));
 *
 * // Partial projection (only id and login):
 * User prj = QUERY.newProjectionBean(u -> { u.name = null; u.profile = null; ... });
 * }</pre>
 *
 * @param <B> domain bean type
 * @param <T> schema class type (e.g. TUser)
 */
@SuppressWarnings("java:S4276") // getters use boxed types as projection sentinels (null = field excluded from the SELECT)
public class JsonQueryBuilder<B, T extends Table<?>> {

    // :: Functional callback for projection (chain of responsibility)

    @FunctionalInterface
    private interface FieldProjectionCallback<B, T> {

        @SuppressWarnings("unchecked")
        static <B, T> FieldProjectionCallback<B, T> noop() {
            return (FieldProjectionCallback<B, T>) NOOP;
        }

        FieldProjectionCallback<?, ?> NOOP = (f, c, b, t) -> {
        };

        void accept(List<JsonFieldEntry> fields, QueryContext ctx, B bean, T table);

        default FieldProjectionCallback<B, T> andThen(FieldProjectionCallback<? super B, ? super T> after) {
            Objects.requireNonNull(after);
            return (fields, ctx, bean, table) -> {
                accept(fields, ctx, bean, table);
                after.accept(fields, ctx, bean, table);
            };
        }
    }

    // :: Functional callback for JSON parsing

    @FunctionalInterface
    private interface FieldSetterCallback<B> {
        void accept(B bean, JsonReader reader) throws IOException;
    }

    // :: Builder fields

    private String tableName;
    private Supplier<B> beanFactory;
    private Function<String, T> tableFactory;
    private Supplier<DSLContext> dslContextSupplier;
    private Consumer<B> fillProjBean;
    private FieldProjectionCallback<B, T> fieldPrjList;
    private Map<String, FieldSetterCallback<B>> fieldSetterMap;
    /**
     * How to ask a projection bean whether each field was requested.
     *
     * <p>
     * Exists for the foreign key shortcut: this is how {@code projectsBeyond} finds out whether the association's
     * projection requests anything beyond the key. Covers every registered field — scalar or relation.
     * </p>
     */
    private final Map<String, Function<B, Object>> fieldPresenceMap = new LinkedHashMap<>();

    /** A scalar field of the mapping: its column, read in the query's context, and its JSON type. */
    record Scalar<T>(JsonQuery.Column<T, ?> column, JsonFieldType type) {
    }

    /** The scalar fields by name: what an aggregate and the distinct values read a field by. */
    private final Map<String, Scalar<T>> scalars = new LinkedHashMap<>();
    /** Translation of this entity's criteria {@code OrderBy}; {@code null} when the entity did not register one. */
    private Ordering<T> ordering;
    private Consumer<B> projectionCheck;
    private Consumer<JsonQueryBuilder<B, T>> lazyInit; // guarded by lazyLock during initialization
    private final ReentrantLock lazyLock = new ReentrantLock();
    private volatile boolean lazyDone = false;

    public JsonQueryBuilder() {
        this.fieldSetterMap = new HashMap<>();
        this.lazyInit = ThrowingConsumer.noop();
        this.fieldPrjList = FieldProjectionCallback.noop();
        this.fillProjBean = ThrowingConsumer.noop();
    }

    // :: Configuration

    /** Base alias for the main table (e.g. "u" for user). */
    public JsonQueryBuilder<B, T> setAlias(String name) {
        this.tableName = name;
        return this;
    }

    /** Domain bean factory (e.g. {@code User::new}). */
    public JsonQueryBuilder<B, T> setBeanFactory(Supplier<B> beanFactory) {
        this.beanFactory = beanFactory;
        return this;
    }

    /** Aliased schema table factory (e.g. {@code alias -> USER.as(alias)}). */
    public JsonQueryBuilder<B, T> setTableFactory(Function<String, T> tableFactory) {
        this.tableFactory = tableFactory;
        return this;
    }

    /**
     * How to translate this entity's criteria {@code OrderBy} into {@code ORDER BY}.
     *
     * <p>
     * The translation is per entity and lives in the repository — it is the one that knows the constants. Registered
     * here, it lets a child collection be ordered with the same vocabulary the root query already uses, without
     * inventing a second one.
     * </p>
     *
     * <p>
     * Receives the criteria as {@code Object} because the child collection carries the criteria of <b>its own</b>
     * entity, which the caller does not know statically; the function checks the type and returns an empty list when
     * it does not recognize it.
     * </p>
     */
    public JsonQueryBuilder<B, T> setOrdering(BiFunction<T, Object, List<SortField<?>>> ordering) {
        return setOrdering((table, criteria, ctx) -> ordering.apply(table, criteria));
    }

    /** The translation of the criteria's {@code OrderBy}, in the query's context: {@code (table, criteria, ctx)}. */
    @FunctionalInterface
    public interface Ordering<T> {
        List<SortField<?>> of(T table, Object criteria, QueryContext ctx);
    }

    /** {@link #setOrdering(BiFunction)}, the order made in the query's context (a translated column's, the ambient's). */
    public JsonQueryBuilder<B, T> setOrdering(Ordering<T> ordering) {
        this.ordering = ordering;
        return this;
    }

    /**
     * What a query that starts from this mapping must not be asked for: before such a query is built, {@code check}
     * receives the projection asked for and refuses what this model cannot deliver ({@code InvalidRequestException},
     * 400). It only refuses — it does not trim the projection and answer the rest.
     *
     * <p>
     * The builder judges no projection: not by the entities in it — the same entity met again is not the same rows (an
     * operator, the operator who changed it, and the operators that one changed are different things) — nor by the size
     * of its collections, which costs nothing to a query that needs no bound. Both are the repository's knowledge of
     * its data: which relation is the way back of which, what nesting is a repetition, and which collection may grow
     * so that it must be asked with a limit ({@code RowCap.requireLimit}). The check runs where a query starts from this
     * mapping ({@code select}, {@code fetchOne}, {@code fetch}, {@code fetchToList} with a projection); reached as a
     * relation of another mapping, the query follows that one's check.
     * </p>
     */
    public JsonQueryBuilder<B, T> setProjectionCheck(Consumer<B> check) {
        this.projectionCheck = check;
        return this;
    }

    /**
     * Supplier of the {@link DSLContext} used by the queries. Each application injects its own (lazy resolution, per
     * execution), keeping {@code framework.jooq} free of any global {@code DSLContext} holder.
     */
    public JsonQueryBuilder<B, T> setDSLContextSupplier(Supplier<DSLContext> dslContextSupplier) {
        this.dslContextSupplier = dslContextSupplier;
        return this;
    }

    /**
     * The table's primary key, resolved on the given instance — which has its own alias inside a subselect.
     *
     * <p>
     * Comes from the table generated by jOOQ, not from a declaration: the schema already knows it. Serves the slicing
     * of a child collection, which needs something to say "these rows, and not the others".
     * </p>
     *
     * @throws IllegalStateException if the table declares no primary key, or if it is composite — a single-column
     *         {@code IN} cannot express it, and emitting approximate SQL would silently return the wrong collection
     */
    @SuppressWarnings("unchecked")
    private static Field<Object> primaryKeyOf(Table<?> table) {
        var pk = table.getPrimaryKey();
        if (pk == null || pk.getFields().isEmpty()) {
            throw new IllegalStateException("collection slicing requires a primary key, and " + table.getName()
                    + " declares none");
        }
        if (pk.getFields().size() > 1) {
            throw new IllegalStateException("collection slicing does not support a composite primary key: "
                    + table.getName() + " has " + pk.getFields().size() + " key columns");
        }
        var column = pk.getFields().get(0);
        var resolved = table.field(column);
        return (Field<Object>) (resolved != null ? resolved : column);
    }

    /**
     * The JSON entry of a child collection (1:N), with the ordering and slice the collection itself declares.
     *
     * <p>
     * Shared by {@code addBeanSetField} and {@code addBeanListField}: what differs between the two is the collection
     * type, not how the subquery is built. Returns {@code null} when there is nothing to project.
     * </p>
     */
    private <C, U extends Table<?>> JsonFieldEntry childCollectionEntry(String fn, Collection<C> childPrjBeans,
            QueryContext ctx, T table, JsonQuery<C, U> childQuery,
            Consumer<JsonChildQueryBuilder<T, U>> childWhereClause) {

        if (childPrjBeans == null || childPrjBeans.isEmpty()) {
            return null;
        }
        var childPrjBean = childPrjBeans.iterator().next();
        if (childPrjBean == null) {
            return null;
        }

        var childQueryBuilder = new JsonChildQueryBuilder<T, U>(ctx, table);
        if (childPrjBeans instanceof HasCriteria hasCriteria) {
            childQueryBuilder.criteria = hasCriteria.getCriteria();
        }
        var clause = (BiConsumer<U, SelectJoinStep<Record1<String>>>) (tbChild, q) -> {
            childQueryBuilder.childTable = tbChild;
            childQueryBuilder.dsl = q;
            childWhereClause.accept(childQueryBuilder);
        };

        // Ordering and slice come from what the collection itself declares: the criteria it carries (HasCriteria)
        // bring the child entity's OrderBy, and HasSlice brings the limit and offset. With neither, the query is the
        // plain aggregation.
        final var listCriteria = childQueryBuilder.criteria;
        Function<U, List<SortField<?>>> order = null;
        if (childQuery.hasOrdering()) {
            // with no order asked for, the child entity's own (by key): an aggregate of rows in no order differs
            // between databases, and between runs of one
            order = tb -> childQuery.orderingOf(tb, listCriteria, ctx);
        }
        Integer limit = null;
        Integer offset = null;
        if (childPrjBeans instanceof HasSlice slice) {
            limit = slice.getLimit();
            offset = slice.getOffset();
        }

        return new JsonFieldEntry(fn,
                DSL.field(childQuery.selectOrdered(ctx, childPrjBean, clause, order, limit, offset)),
                JsonFieldType.RAW_JSON);
    }

    private DSLContext requireDslContext() {
        if (dslContextSupplier == null) {
            throw new IllegalStateException("JsonQueryBuilder: setDSLContextSupplier(...) was not configured");
        }
        return dslContextSupplier.get();
    }



    // :: Scalar field registration

    /** Long field (BIGINT). */
    public JsonQueryBuilder<B, T> addI64(String fn, Function<B, Long> getter,
            BiConsumer<B, Long> setter, Function<T, Field<? extends Number>> jooqField) {
        return addI64(fn, getter, setter, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addI64} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public JsonQueryBuilder<B, T> addI64(String fn,
            Function<B, Long> getter,
            BiConsumer<B, Long> setter,
            JsonQuery.Column<T, Number> jooqField) {

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, 0L));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.NUMBER));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.NUMBER));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.NUMBER) {
                setter.accept(bean, reader.nextLong());
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /** Integer field (INT). */
    public JsonQueryBuilder<B, T> addI32(String fn, Function<B, Integer> getter,
            BiConsumer<B, Integer> setter, Function<T, Field<? extends Number>> jooqField) {
        return addI32(fn, getter, setter, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addI32} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public JsonQueryBuilder<B, T> addI32(String fn,
            Function<B, Integer> getter,
            BiConsumer<B, Integer> setter,
            JsonQuery.Column<T, Number> jooqField) {

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, 0));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.NUMBER));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.NUMBER));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.NUMBER) {
                setter.accept(bean, reader.nextInt());
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /**
     * Scalar Enum field (VARCHAR in the database, Java enum in the application).
     *
     * <p>
     * The {@code parser} must be the enum's own lookup method (e.g. {@code Role::parse}). It must return
     * {@code null} for unknown or null values — never throw.
     *
     * @param enumClass enum class; used to obtain the projection sentinel via {@code getEnumConstants()[0]}
     * @param parser    deserialization function String → E (e.g. {@code Role::parse})
     */
    public <E extends Enum<E>> JsonQueryBuilder<B, T> addEnm(String fn,
            Function<B, E> getter,
            BiConsumer<B, E> setter,
            Class<E> enumClass,
            Function<String, E> parser,
            Function<T, Field<String>> jooqField) {
        return addEnm(fn, getter, setter, enumClass, parser, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addEnm} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public <E extends Enum<E>> JsonQueryBuilder<B, T> addEnm(String fn,
            Function<B, E> getter,
            BiConsumer<B, E> setter,
            Class<E> enumClass,
            Function<String, E> parser,
            JsonQuery.Column<T, String> jooqField) {

        E sentinel = enumClass.getEnumConstants()[0];

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, sentinel));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.STRING));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.STRING));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() != JsonToken.NULL) {
                setter.accept(bean, parser.apply(reader.nextString()));
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /** String field (VARCHAR). */
    public JsonQueryBuilder<B, T> addStr(String fn, Function<B, String> getter,
            BiConsumer<B, String> setter, Function<T, Field<String>> jooqField) {
        return addStr(fn, getter, setter, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addStr} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public JsonQueryBuilder<B, T> addStr(String fn,
            Function<B, String> getter,
            BiConsumer<B, String> setter,
            JsonQuery.Column<T, String> jooqField) {

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, ""));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.STRING));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.STRING));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() != JsonToken.NULL) {
                setter.accept(bean, reader.nextString());
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /** Boolean field. */
    public JsonQueryBuilder<B, T> addBit(String fn, Function<B, Boolean> getter,
            BiConsumer<B, Boolean> setter, Function<T, Field<Boolean>> jooqField) {
        return addBit(fn, getter, setter, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addBit} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public JsonQueryBuilder<B, T> addBit(String fn,
            Function<B, Boolean> getter,
            BiConsumer<B, Boolean> setter,
            JsonQuery.Column<T, Boolean> jooqField) {

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, Boolean.FALSE));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.BOOLEAN));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.BOOLEAN));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.BOOLEAN) {
                setter.accept(bean, reader.nextBoolean());
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /** OffsetDateTime field (TIMESTAMPTZ). */
    public JsonQueryBuilder<B, T> addOdt(String fn, Function<B, OffsetDateTime> getter,
            BiConsumer<B, OffsetDateTime> setter, Function<T, Field<OffsetDateTime>> jooqField) {
        return addOdt(fn, getter, setter, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addOdt} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public JsonQueryBuilder<B, T> addOdt(String fn,
            Function<B, OffsetDateTime> getter,
            BiConsumer<B, OffsetDateTime> setter,
            JsonQuery.Column<T, OffsetDateTime> jooqField) {

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, OffsetDateTime.MIN));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.DATETIME));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.DATETIME));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.STRING) {
                setter.accept(bean, OffsetDateTime.parse(reader.nextString()));
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /**
     * An instant kept in a TIMESTAMP column (without time zone) as UTC: an {@link OffsetDateTime} in the domain, written
     * with {@link #toUtcLdt}. Reading accepts full ISO-8601 and H2's form ({@code yyyy-MM-dd HH:mm:ss[.n]}).
     */
    public JsonQueryBuilder<B, T> addUtc(String fn, Function<B, OffsetDateTime> getter,
            BiConsumer<B, OffsetDateTime> setter, Function<T, Field<java.time.LocalDateTime>> jooqField) {
        return addUtc(fn, getter, setter, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addUtc} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public JsonQueryBuilder<B, T> addUtc(String fn,
            Function<B, OffsetDateTime> getter,
            BiConsumer<B, OffsetDateTime> setter,
            JsonQuery.Column<T, java.time.LocalDateTime> jooqField) {

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, OffsetDateTime.MIN));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.DATETIME));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.DATETIME));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.STRING) {
                setter.accept(bean, parseTimestamp(reader.nextString()));
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /** LocalDateTime field (TIMESTAMP without time zone): the wall-clock time, with no zone. */
    public JsonQueryBuilder<B, T> addLdt(String fn, Function<B, LocalDateTime> getter,
            BiConsumer<B, LocalDateTime> setter, Function<T, Field<LocalDateTime>> jooqField) {
        return addLdt(fn, getter, setter, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addLdt} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public JsonQueryBuilder<B, T> addLdt(String fn,
            Function<B, LocalDateTime> getter,
            BiConsumer<B, LocalDateTime> setter,
            JsonQuery.Column<T, LocalDateTime> jooqField) {

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, LocalDateTime.MIN));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.DATETIME));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.DATETIME));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.STRING) {
                setter.accept(bean, LocalDateTime.parse(reader.nextString()
                        .replace(' ', 'T'))); // H2: "2024-01-15 10:30:00"
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /** LocalDate field (DATE): a day, with no time and no zone. */
    public JsonQueryBuilder<B, T> addDay(String fn, Function<B, LocalDate> getter,
            BiConsumer<B, LocalDate> setter, Function<T, Field<LocalDate>> jooqField) {
        return addDay(fn, getter, setter, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addDay} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public JsonQueryBuilder<B, T> addDay(String fn,
            Function<B, LocalDate> getter,
            BiConsumer<B, LocalDate> setter,
            JsonQuery.Column<T, LocalDate> jooqField) {

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, LocalDate.MIN));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.DATE));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.DATE));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.STRING) {
                setter.accept(bean, LocalDate.parse(reader.nextString()));
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /** LocalTime field (TIME): a time of day, with no date and no zone. */
    public JsonQueryBuilder<B, T> addTim(String fn, Function<B, LocalTime> getter,
            BiConsumer<B, LocalTime> setter, Function<T, Field<LocalTime>> jooqField) {
        return addTim(fn, getter, setter, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addTim} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public JsonQueryBuilder<B, T> addTim(String fn,
            Function<B, LocalTime> getter,
            BiConsumer<B, LocalTime> setter,
            JsonQuery.Column<T, LocalTime> jooqField) {

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, LocalTime.MIN));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.TIME));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.TIME));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.STRING) {
                setter.accept(bean, LocalTime.parse(reader.nextString()));
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /**
     * The value to write to a TIMESTAMP column without time zone read by {@link #addUtc}: the same instant, in UTC —
     * reading interprets the column as UTC. {@code null} for {@code null}.
     */
    public static java.time.LocalDateTime toUtcLdt(OffsetDateTime value) {
        if (value == null) {
            return null;
        }
        // what a TIMESTAMP keeps: microseconds — a database that rounds instead would turn 9999-12-31T23:59:59.9999999
        // into the year 10000, which reads back as no date at all, and every listing of the table would fail
        var utc = value.withOffsetSameInstant(java.time.ZoneOffset.UTC)
                .toLocalDateTime()
                .truncatedTo(java.time.temporal.ChronoUnit.MICROS);
        if (utc.getYear() < 1 || utc.getYear() > 9999) {
            throw new InvalidRequestException("A date is out of the years 1 to 9999: " + value);
        }
        return utc;
    }

    /**
     * A timestamp of the database's JSON: with a zone ({@code Z}, or an offset after the time), as it is; without one —
     * a {@code TIMESTAMP} column, the common case — as UTC. The zone is looked for before parsing, so the common case
     * costs no exception.
     */
    static OffsetDateTime parseTimestamp(String s) {
        var text = s.replace(' ', 'T'); // H2: "2024-01-15 10:30:00" or "2024-01-15 10:30:00.123456"
        if (hasZone(text)) {
            return OffsetDateTime.parse(text);
        }
        return java.time.LocalDateTime.parse(text)
                .atOffset(java.time.ZoneOffset.UTC);
    }

    /** Whether an ISO date-time ends in a zone: {@code Z}, or {@code +}/{@code -} after the date's part. */
    private static boolean hasZone(String text) {
        if (text.endsWith("Z") || text.endsWith("z")) {
            return true;
        }
        var time = text.indexOf('T');
        return time >= 0 && (text.indexOf('+', time) >= 0 || text.indexOf('-', time) >= 0);
    }

    /** Double field (DOUBLE PRECISION / NUMERIC). */
    public JsonQueryBuilder<B, T> addF64(String fn, Function<B, Double> getter,
            BiConsumer<B, Double> setter, Function<T, Field<? extends Number>> jooqField) {
        return addF64(fn, getter, setter, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addF64} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public JsonQueryBuilder<B, T> addF64(String fn,
            Function<B, Double> getter,
            BiConsumer<B, Double> setter,
            JsonQuery.Column<T, Number> jooqField) {

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, 0.0));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.NUMBER));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.NUMBER));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.NUMBER) {
                setter.accept(bean, reader.nextDouble());
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /** BigDecimal field (DECIMAL / NUMERIC). */
    public JsonQueryBuilder<B, T> addDec(String fn, Function<B, java.math.BigDecimal> getter,
            BiConsumer<B, java.math.BigDecimal> setter, Function<T, Field<? extends Number>> jooqField) {
        return addDec(fn, getter, setter, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addDec} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public JsonQueryBuilder<B, T> addDec(String fn,
            Function<B, java.math.BigDecimal> getter,
            BiConsumer<B, java.math.BigDecimal> setter,
            JsonQuery.Column<T, Number> jooqField) {

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, java.math.BigDecimal.ZERO));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.NUMBER));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.NUMBER));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.NUMBER) {
                setter.accept(bean, new java.math.BigDecimal(reader.nextString()));
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /** byte[] field (BINARY / BLOB). Serialized as Base64 in the JSON. */
    public JsonQueryBuilder<B, T> addBin(String fn, Function<B, byte[]> getter,
            BiConsumer<B, byte[]> setter, Function<T, Field<byte[]>> jooqField) {
        return addBin(fn, getter, setter, (table, ctx) -> jooqField.apply(table));
    }

    /** {@code addBin} with the column read in the query's context: {@code (table, ctx) -> column}. */
    public JsonQueryBuilder<B, T> addBin(String fn,
            Function<B, byte[]> getter,
            BiConsumer<B, byte[]> setter,
            JsonQuery.Column<T, byte[]> jooqField) {

        this.fillProjBean = this.fillProjBean.andThen(bean -> setter.accept(bean, new byte[0]));

        this.fieldPresenceMap.put(fn, getter::apply);
        this.scalars.put(fn, new Scalar<>(jooqField, JsonFieldType.BINARY));

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx0, bean, table) -> {
            if (getter.apply(bean) != null) {
                fields.add(new JsonFieldEntry(fn, jooqField.of(table, ctx0), JsonFieldType.BINARY));
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.STRING) {
                setter.accept(bean, java.util.Base64.getMimeDecoder().decode(reader.nextString()));
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    // :: Lazy (defer child query registration)

    /**
     * Defers field registration (typically child collections) until the first execution. Avoids circular dependencies
     * and expensive initialization.
     */
    public JsonQueryBuilder<B, T> lazy(Consumer<JsonQueryBuilder<B, T>> initCallback) {
        var prev = this.lazyInit;
        this.lazyInit = me -> {
            prev.accept(me);
            initCallback.accept(me);
        };
        return this;
    }

    /** Runs the lazy initialization exactly once, thread-safe via double-checked locking with ReentrantLock. */
    void runLazyInit() {
        if (!lazyDone) {
            lazyLock.lock();
            try {
                if (!lazyDone) {
                    lazyInit.accept(this);
                    lazyDone = true;
                }
            } finally {
                lazyLock.unlock();
            }
        }
    }

    // :: Child collections (1:N) — correlated subselect

    /**
     * Registers a Set&lt;ChildBean&gt; field loaded via correlated subselect.
     *
     * @param fn         JSON name of the field
     * @param getter     getter of the Set on the parent bean
     * @param setter     setter of the Set on the parent bean
     * @param childQuery JsonQuery built for the child bean
     * @param childWhere callback that defines the correlation (WHERE child.fk = parent.pk)
     */
    public <C, U extends Table<?>> JsonQueryBuilder<B, T> addBeanSetField(String fn,
            Function<B, Set<C>> getter,
            BiConsumer<B, Set<C>> setter,
            JsonQuery<C, U> childQuery,
            Consumer<JsonChildQueryBuilder<T, U>> childWhereClause) {

        this.fieldPresenceMap.put(fn, getter::apply);

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx, bean, table) -> {
            var entry = childCollectionEntry(fn, getter.apply(bean), ctx, table, childQuery, childWhereClause);
            if (entry != null) {
                fields.add(entry);
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                var beanSet = new LinkedHashSet<C>();
                reader.beginArray();
                while (reader.hasNext()) {
                    C childBean = childQuery.parseJson(reader);
                    if (childBean != null) {
                        beanSet.add(childBean);
                    }
                }
                reader.endArray();
                setter.accept(bean, beanSet);
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /**
     * Registers a List&lt;ChildBean&gt; field loaded via correlated subselect.
     */
    public <C, U extends Table<?>> JsonQueryBuilder<B, T> addBeanListField(String fn,
            Function<B, List<C>> getter,
            BiConsumer<B, List<C>> setter,
            JsonQuery<C, U> childQuery,
            Consumer<JsonChildQueryBuilder<T, U>> childWhereClause) {

        this.fieldPresenceMap.put(fn, getter::apply);

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx, bean, table) -> {
            var entry = childCollectionEntry(fn, getter.apply(bean), ctx, table, childQuery, childWhereClause);
            if (entry != null) {
                fields.add(entry);
            }
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.BEGIN_ARRAY) {
                var beanList = new ArrayList<C>();
                reader.beginArray();
                while (reader.hasNext()) {
                    var childBean = childQuery.parseJson(reader);
                    if (childBean != null) {
                        beanList.add(childBean);
                    }
                }
                reader.endArray();
                setter.accept(bean, beanList);
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    /**
     * Registers a ChildBean field (1:1 relation) loaded via subselect.
     */
    public <C, U extends Table<?>> JsonQueryBuilder<B, T> addBeanField(String fn,
            Function<B, C> getter,
            BiConsumer<B, C> setter,
            JsonQuery<C, U> childQuery,
            Consumer<JsonChildQueryBuilder<T, U>> childWhereClause) {

        return addBeanField(fn, getter, setter, childQuery, childWhereClause, null);
    }

    /**
     * Same as above, declaring <b>which column of this table holds the key</b> of the associated entity.
     *
     * <p>
     * With the key declared, a projection that requests nothing beyond it is built from the row itself, and the
     * subselect does not happen — the common case of {@code newProjection()}, which brings the association only to
     * carry the id. Without the key, or when the projection requests any other field, the relation is resolved through
     * the subselect.
     * </p>
     *
     * <p>
     * <b>The names declared in the key are those of the child's JSON</b>, not those of this table: that is how the
     * reading on the other side recognizes the object that comes out of here.
     * </p>
     *
     * @param key declares the child-field → this-table-column mapping; {@code null} disables the shortcut
     */
    public <C, U extends Table<?>> JsonQueryBuilder<B, T> addBeanField(String fn,
            Function<B, C> getter,
            BiConsumer<B, C> setter,
            JsonQuery<C, U> childQuery,
            Consumer<JsonChildQueryBuilder<T, U>> childWhereClause,
            Consumer<RelationKey<T>> key) {

        this.fieldPresenceMap.put(fn, getter::apply);

        final RelationKey<T> relationKey;
        if (key == null) {
            relationKey = null;
        } else {
            relationKey = new RelationKey<>();
            key.accept(relationKey);
        }

        this.fieldPrjList = this.fieldPrjList.andThen((fields, ctx, bean, table) -> {
            var childPrjBean = getter.apply(bean);
            if (childPrjBean == null) {
                return;
            }

            // The key is already in this row: if the associated projection requests nothing else, building it here
            // avoids a subselect that would only rediscover the foreign key column. A key whose every column is NULL
            // names no row, so the object is absent, as the subselect finds none.
            if (relationKey != null && !relationKey.isEmpty()
                    && !childQuery.projectsBeyond(childPrjBean, relationKey.names())) {
                var dialect = JsonDialect.of(ctx.dsl().dialect());
                var entries = relationKey.entries(table);
                var noKey = DSL.and(entries.stream()
                        .map(e -> e.field()
                                .isNull())
                        .toList());
                fields.add(new JsonFieldEntry(fn, DSL.when(noKey, DSL.castNull(String.class))
                        .otherwise(dialect.jsonObject(entries)), JsonFieldType.RAW_JSON));
                return;
            }

            var childQueryBuilder = new JsonChildQueryBuilder<T, U>(ctx, table);
            var clause = (BiConsumer<U, SelectJoinStep<Record1<String>>>) (tbChild, q) -> {
                childQueryBuilder.childTable = tbChild;
                childQueryBuilder.dsl = q;
                childWhereClause.accept(childQueryBuilder);
            };

            fields.add(new JsonFieldEntry(fn,
                    DSL.field(childQuery.select(ctx, childPrjBean, clause, false)), JsonFieldType.RAW_JSON));
        });

        this.fieldSetterMap.put(fn, (bean, reader) -> {
            if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                var childBean = childQuery.parseJson(reader);
                setter.accept(bean, childBean);
            } else {
                reader.skipValue();
            }
        });
        return this;
    }

    // :: Build

    /**
     * Builds the immutable query instance, ready for execution.
     */
    public JsonQuery<B, T> build() {
        return built(null);
    }

    /** The query, its statements asked with the ambient values given ({@code null}: none). */
    private JsonQuery<B, T> built(QueryAmbient ambient) {
        final JsonQueryBuilder<B, T> me = this;

        return new JsonQuery<>() {

            @Override
            public QueryAmbient ambient() {
                return ambient;
            }

            @Override
            public JsonQuery<B, T> withAmbient(QueryAmbient values) {
                return me.built(values);
            }

            @Override
            public QueryContext newContext() {
                return new QueryContext(me.requireDslContext(), ambient);
            }

            @Override
            public B newBean() {
                return me.beanFactory.get();
            }

            @Override
            public B newProjectionBean() {
                B bean = me.beanFactory.get();
                me.fillProjBean.accept(bean);
                return bean;
            }

            @Override
            public B newProjectionBean(Consumer<B> adapt) {
                B bean = me.beanFactory.get();
                me.fillProjBean.accept(bean);
                adapt.accept(bean);
                return bean;
            }

            @Override
            public T newTable(String alias) {
                return me.tableFactory.apply(alias);
            }

            @Override
            public SelectQuery<Record1<String>> select(B prjBean,
                    BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause) {
                if (prjBean != null && me.projectionCheck != null) {
                    me.projectionCheck.accept(prjBean);
                }
                var ctx = newContext();
                var query = select(ctx, prjBean, whereClause, false);
                ctx.checkJoins();
                return query;
            }

            @Override
            public SelectQuery<Record1<String>> select(QueryContext ctx, B prjBean,
                    BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause, boolean isAgg) {
                me.runLazyInit();

                var tbRoot = me.tableFactory.apply(me.tableName + ctx.nextUniqueInt());
                var dialect = JsonDialect.of(ctx.dsl().dialect());

                var prjField = isAgg
                        ? dialect.jsonArrayAgg(projection(ctx, tbRoot, prjBean))
                        : projection(ctx, tbRoot, prjBean);

                var joinStep = ctx.dsl()
                        .select(prjField.as(me.tableName + "_json"))
                        .from(tbRoot);
                ctx.attachJoins(joinStep.getQuery(), tbRoot);

                whereClause.accept(tbRoot, joinStep);
                return joinStep.getQuery();
            }

            @Override
            public Field<String> projection(QueryContext ctx, T jooqTable, B prjBean) {
                me.runLazyInit();
                var entries = new ArrayList<JsonFieldEntry>();
                me.fieldPrjList.accept(entries, ctx,
                        prjBean != null ? prjBean : this.newProjectionBean(), jooqTable);
                var dialect = JsonDialect.of(ctx.dsl().dialect());
                return dialect.jsonObject(entries);
            }

            @Override
            public boolean hasOrdering() {
                return me.ordering != null;
            }

            @Override
            public List<SortField<?>> orderingOf(T table, Object criteria, QueryContext ctx) {
                if (me.ordering == null) {
                    return List.of();
                }
                var sort = me.ordering.of(table, criteria, ctx);
                return sort != null ? sort : List.of();
            }

            @Override
            public SelectQuery<Record1<String>> selectOrdered(QueryContext ctx, B prjBean,
                    BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause,
                    Function<T, List<SortField<?>>> order, Integer limit, Integer offset) {
                me.runLazyInit();
                // a collection follows the cap of a query: what a fetch refuses at the top is not asked one level down
                if (limit != null && limit > RowCap.MAX_ROWS) {
                    throw new InvalidRequestException("'limit' of a collection above the maximum of "
                            + RowCap.MAX_ROWS + " rows");
                }

                if (order == null && limit == null && offset == null) {
                    // Without ordering or slice, the plain aggregation: one query fewer, and whoever requests
                    // nothing gets the simplest plan.
                    return select(ctx, prjBean, whereClause, true);
                }

                var tbRoot = me.tableFactory.apply(me.tableName + ctx.nextUniqueInt());
                var dialect = JsonDialect.of(ctx.dsl().dialect());

                var sort = order != null ? order.apply(tbRoot) : null;
                if (sort != null && !sort.isEmpty() && !dialect.supportsOrderedAggregation()) {
                    // Refuses instead of returning the collection out of the requested order: a wrongly ordered
                    // result passes for correct, and the error only shows up far from here.
                    throw new UnsupportedOperationException("the dialect " + ctx.dsl().dialect()
                            + " cannot order inside the aggregation; order the collection on the application side");
                }

                if ((limit != null || offset != null) && dialect.supportsCorrelatedDerivedTable()) {
                    return selectSliced(ctx, prjBean, whereClause, order, limit, offset, dialect);
                }

                // The ordering goes INSIDE the aggregation. Wrapping this query in a derived table — where a plain
                // ORDER BY would fit — would put the correlation with the parent row out of reach: a derived table
                // does not see the outer scope, and the database answers "column parent.id not found".
                var agg = ctx.dsl()
                        .select(dialect.jsonArrayAgg(projection(ctx, tbRoot, prjBean), sort)
                                .as(me.tableName + "_json"))
                        .from(tbRoot);
                ctx.attachJoins(agg.getQuery(), tbRoot);
                whereClause.accept(tbRoot, agg);
                var aggQuery = agg.getQuery();

                // The slice does not fit in the aggregation, and for the same reason it does not fit in a derived
                // table. It comes out as an IN over the primary key: a correlated subquery — this one does see the
                // parent — that repeats the same filter, orders and cuts, returning the keys of the rows that stay.
                if (limit != null || offset != null) {
                    var tbSlice = me.tableFactory.apply(me.tableName + ctx.nextUniqueInt());
                    var keep = ctx.dsl().select(primaryKeyOf(tbSlice)).from(tbSlice);
                    ctx.attachJoins(keep.getQuery(), tbSlice);

                    // The whereClause is typed on the projection's Record because that is how the rest of the API
                    // uses it; here it only adds conditions, and the projected column's type does not reach it.
                    @SuppressWarnings("unchecked")
                    var keepAsProjection = (SelectJoinStep<Record1<String>>) (SelectJoinStep<?>) keep;
                    whereClause.accept(tbSlice, keepAsProjection);

                    var keepQuery = keep.getQuery();
                    var sliceSort = order != null ? order.apply(tbSlice) : null;
                    if (sliceSort != null && !sliceSort.isEmpty()) {
                        keepQuery.addOrderBy(sliceSort);
                    }
                    if (limit != null) {
                        keepQuery.addLimit(limit.intValue());
                    }
                    if (offset != null) {
                        keepQuery.addOffset(offset.intValue());
                    }

                    aggQuery.addConditions(primaryKeyOf(tbRoot).in(keepQuery));
                }

                return aggQuery;
            }

            /**
             * The slice of a collection where a derived table may refer to the parent row (PostgreSQL): the rows are
             * read once — filtered, ordered and cut in the derived table — and aggregated from it. The other form, an
             * {@code IN} over the primary key, reads them to choose the keys and then again, one by one, by key.
             */
            private SelectQuery<Record1<String>> selectSliced(QueryContext ctx, B prjBean,
                    BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause,
                    Function<T, List<SortField<?>>> order, Integer limit, Integer offset, JsonDialect dialect) {
                var tbSlice = me.tableFactory.apply(me.tableName + ctx.nextUniqueInt());
                var slice = ctx.dsl().select(tbSlice.fields()).from(tbSlice);
                ctx.attachJoins(slice.getQuery(), tbSlice);

                // The whereClause is typed on the projection's Record because that is how the rest of the API uses
                // it; here it only adds conditions, and the projected column's type does not reach it.
                @SuppressWarnings("unchecked")
                var sliceAsProjection = (SelectJoinStep<Record1<String>>) (SelectJoinStep<?>) slice;
                whereClause.accept(tbSlice, sliceAsProjection);

                var sliceQuery = slice.getQuery();
                var sliceSort = order != null ? order.apply(tbSlice) : null;
                if (sliceSort != null && !sliceSort.isEmpty()) {
                    sliceQuery.addOrderBy(sliceSort);
                }
                if (limit != null) {
                    sliceQuery.addLimit(limit.intValue());
                }
                if (offset != null) {
                    sliceQuery.addOffset(offset.intValue());
                }

                // The rows that stay, under the alias the projection reads its columns from. The order is said again
                // inside the aggregation: only there is it the order of the array.
                var tbRoot = me.tableFactory.apply(me.tableName + ctx.nextUniqueInt());
                var sort = order != null ? order.apply(tbRoot) : null;
                return ctx.attachJoins(ctx.dsl()
                        .select(dialect.jsonArrayAgg(projection(ctx, tbRoot, prjBean), sort)
                                .as(me.tableName + "_json"))
                        .from(sliceQuery.asTable(tbRoot.getName()))
                        .getQuery(), tbRoot);
            }

            @Override
            public boolean projectsBeyond(B prjBean, Collection<String> fields) {
                me.runLazyInit();
                if (prjBean == null) {
                    return false;
                }
                for (var e : me.fieldPresenceMap.entrySet()) {
                    if (!fields.contains(e.getKey()) && e.getValue().apply(prjBean) != null) {
                        return true;
                    }
                }
                return false;
            }

            @Override
            public B parseJson(String json) {
                me.runLazyInit();
                B bean = me.beanFactory.get();
                try (var strReader = new StringReader(json);
                        var jsonReader = new JsonReader(strReader)) {
                    jsonReader.setStrictness(Strictness.LENIENT);
                    me.doParseJson(bean, jsonReader);
                } catch (IOException e) {
                    throw new IllegalStateException("JSON parse error", e);
                }
                return bean;
            }

            @Override
            public B parseJson(JsonReader jsonReader) {
                me.runLazyInit();
                B bean = me.beanFactory.get();
                try {
                    me.doParseJson(bean, jsonReader);
                } catch (IOException e) {
                    throw new IllegalStateException("JSON parse error", e);
                }
                return bean;
            }

            @Override
            public B fetchOne(B prjBean, BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause) {
                var query = this.select(prjBean, whereClause);
                var rec = query.fetchOne();
                if (rec != null && rec.value1() != null) {
                    return this.parseJson(rec.value1());
                }
                return null;
            }

            @Override
            public Stream<B> fetch(B prjBean, BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause) {
                var query = this.select(prjBean, whereClause);
                return query.stream()
                        .filter(rec -> rec.value1() != null)
                        .map(rec -> this.parseJson(rec.value1()));
            }

            @Override
            public List<B> fetchToList(B prjBean, BiConsumer<T, SelectJoinStep<Record1<String>>> whereClause) {
                try (var stream = this.fetch(prjBean, whereClause)) {
                    return stream.toList();
                }
            }

            @Override
            public int fetchCount(BiConsumer<T, SelectJoinStep<Record1<Integer>>> whereClause) {
                var ctx = newContext();
                var root = me.tableFactory.apply(ctx.alias(me.tableName));
                var q = ctx.dsl()
                        .selectCount()
                        .from(root);
                ctx.attachJoins(q.getQuery(), root);
                whereClause.accept(root, q);
                ctx.checkJoins();
                return q.fetchOne().value1();
            }

            @Override
            public SelectQuery<Record1<String>> select(B prjBean, Where<T, Record1<String>> whereClause) {
                if (prjBean != null && me.projectionCheck != null) {
                    me.projectionCheck.accept(prjBean);
                }
                var ctx = newContext();
                var query = select(ctx, prjBean, (t, q) -> whereClause.accept(t, q, ctx), false);
                ctx.checkJoins();
                return query;
            }

            @Override
            public B fetchOne(B prjBean, Where<T, Record1<String>> whereClause) {
                var rec = this.select(prjBean, whereClause).fetchOne();
                return rec != null && rec.value1() != null ? this.parseJson(rec.value1()) : null;
            }

            @Override
            public Stream<B> fetch(B prjBean, Where<T, Record1<String>> whereClause) {
                return this.select(prjBean, whereClause)
                        .stream()
                        .filter(rec -> rec.value1() != null)
                        .map(rec -> this.parseJson(rec.value1()));
            }

            @Override
            public List<B> fetchToList(B prjBean, Where<T, Record1<String>> whereClause) {
                try (var stream = this.fetch(prjBean, whereClause)) {
                    return stream.toList();
                }
            }

            @Override
            public int fetchCount(Where<T, Record1<Integer>> whereClause) {
                var ctx = newContext();
                return fetchCount((t, q) -> whereClause.accept(t, q, ctx));
            }

            @Override
            public Counted<B> fetchAndCount(B prjBean, Conditions<T> where, Order<T> order, int offset, int limit) {
                if (prjBean != null && me.projectionCheck != null) {
                    me.projectionCheck.accept(prjBean);
                }
                me.runLazyInit();
                var ctx = newContext();
                var dsl = ctx.dsl();

                // The count: a select of its own, with its own alias, in the slice's select list as an uncorrelated
                // scalar subquery. PostgreSQL runs it once (an InitPlan) and plans it apart from the slice: sharing one
                // scan between the two (a window count) makes the count pay for the slice's order, and the slice for
                // the count's full read.
                var tbCount = me.tableFactory.apply(me.tableName + ctx.nextUniqueInt());
                var count = dsl.selectCount()
                        .from(tbCount)
                        .getQuery();
                ctx.attachJoins(count, tbCount);
                count.addConditions(where.of(tbCount, ctx));
                var total = count;

                var tbRoot = me.tableFactory.apply(me.tableName + ctx.nextUniqueInt());
                var json = projection(ctx, tbRoot, prjBean).as(me.tableName + "_json");
                var totalField = DSL.field(total).as(TOTAL_COLUMN);
                var query = dsl.select(json, totalField)
                        .from(tbRoot)
                        .getQuery();
                ctx.attachJoins(query, tbRoot);
                query.addConditions(where.of(tbRoot, ctx));
                var sort = order != null ? order.of(tbRoot, ctx) : null;
                if (sort != null && !sort.isEmpty()) {
                    query.addOrderBy(sort);
                }
                if (limit > 0) {
                    query.addLimit(limit);
                }
                if (offset > 0) {
                    query.addOffset(offset);
                }
                ctx.checkJoins();

                var items = new ArrayList<B>();
                Integer totalItems = null;
                for (var rec : query.fetch()) {
                    totalItems = rec.get(TOTAL_COLUMN, Integer.class);
                    var value = rec.get(0, String.class);
                    if (value != null) {
                        items.add(parseJson(value));
                    }
                }
                if (totalItems == null) {
                    // No row brought the total: none match (when nothing was skipped), or the slice starts past the
                    // last one — the one case that asks again.
                    totalItems = offset > 0 ? total.fetchOne().value1() : 0;
                }
                return new Counted<>(items, totalItems);
            }

            @Override
            public DistinctValues distinctValues(String field, Conditions<T> where, DistinctValues.Options options) {
                me.runLazyInit();
                var checked = DistinctValues.check(options);
                var what = me.tableName + "." + field;
                var scalar = me.scalars.get(field);
                if (scalar == null) {
                    throw new InvalidRequestException("distinct values: " + what
                            + " is not a scalar field of the mapping");
                }
                if (scalar.type() == JsonFieldType.BINARY || scalar.type() == JsonFieldType.DATETIME
                        || scalar.type() == JsonFieldType.RAW_JSON) {
                    throw new InvalidRequestException("distinct values of " + what + ", a field of type "
                            + scalar.type());
                }
                var labelName = checked.label();
                var label = labelName == null ? null : me.scalars.get(labelName);
                if (labelName != null && (label == null || label.type() != JsonFieldType.STRING
                        || labelName.equals(field))) {
                    throw new InvalidRequestException("distinct values of " + what + " labelled by " + labelName
                            + ", which is not another text field of the mapping");
                }
                if ("".equals(checked.text())) {
                    return new DistinctValues(List.of(), false);
                }
                // a text is looked for in the label, when there is one
                if (checked.text() != null && label == null && scalar.type() != JsonFieldType.STRING) {
                    throw new InvalidRequestException("distinct values of " + what + " by a text need a text field");
                }
                var labelled = label != null;
                var size = DistinctValues.candidates(checked.limit());

                record Read(List<DistinctValues.Value> values, boolean more) {
                }
                java.util.function.Function<JsonQuery.Conditions<T>, Read> read = extra -> {
                    var spec = new AggregateSpec<T>();
                    if (labelled) {
                        spec.groupBy("l", labelName)
                                .orderBy("l");
                    }
                    spec.groupBy("v", field)
                            .orderBy("v")
                            .measure("n", Measure.count())
                            .where((t, ctx) -> DSL.and(conditionOf(where, t, ctx), scalar.column()
                                    .of(t, ctx)
                                    .isNotNull(), extra.of(t, ctx)))
                            .limit(size + 1);
                    var rows = aggregate(spec);
                    var values = rows.stream()
                            .limit(size)
                            .map(r -> new DistinctValues.Value(r.get("v"), r.get("n", Long.class),
                                    labelled ? r.get("l", String.class) : null))
                            .toList();
                    return new Read(values, rows.size() > size);
                };

                if (checked.text() == null) {
                    var all = read.apply((t, ctx) -> DSL.noCondition());
                    var values = new ArrayList<>(all.values());
                    if (checked.blank()) {
                        var blank = aggregate(new AggregateSpec<T>().measure("n", Measure.count())
                                .where((t, ctx) -> DSL.and(conditionOf(where, t, ctx), scalar.column()
                                        .of(t, ctx)
                                        .isNull())));
                        var count = blank.isEmpty() ? 0L : blank.get(0)
                                .get("n", Long.class);
                        if (count > 0) {
                            values.add(0, new DistinctValues.Value(null, count, null));
                        }
                    }
                    return DistinctValues.answer(values, checked, all.more(), labelled);
                }

                // the values that start with the text first; those that have it elsewhere, if the first do not fill
                var pattern = TextCriterion.escape(checked.text());
                java.util.function.BiFunction<T, QueryContext, Field<String>> searched = (t, ctx) -> {
                    @SuppressWarnings("unchecked")
                    var column = (Field<String>) (labelled ? label : scalar).column()
                            .of(t, ctx);
                    return CriterionTranslator.folded(column);
                };
                JsonQuery.Conditions<T> starts = (t, ctx) -> searched.apply(t, ctx)
                        .like(pattern + "%", TextCriterion.ESCAPE);
                var first = read.apply(starts);
                if (first.values()
                        .size() > checked.limit()) {
                    return DistinctValues.answer(first.values(), checked, true, labelled);
                }
                var rest = read.apply((t, ctx) -> DSL.and(searched.apply(t, ctx)
                        .like("%" + pattern + "%", TextCriterion.ESCAPE), DSL.not(starts.of(t, ctx))));
                var values = new ArrayList<>(first.values());
                values.addAll(rest.values());
                return DistinctValues.answer(values, checked, first.more() || rest.more(), labelled);
            }

            @Override
            public List<AggregateRow> aggregate(AggregateSpec<T> spec) {
                me.runLazyInit();
                var ctx = newContext();
                var table = me.tableFactory.apply(ctx.alias(me.tableName));

                var groups = new LinkedHashMap<String, Field<?>>();
                spec.groups()
                        .forEach((name, source) -> groups.put(name, me.sourceOf(source, table, ctx)));
                var all = new LinkedHashMap<String, Field<?>>(groups);
                spec.measures()
                        .forEach((name, measure) -> all.put(name, me.measureOf(measure, table, ctx)));
                if (all.isEmpty()) {
                    throw new InvalidRequestException("aggregate: nothing to select");
                }

                // the order asked for, then the group keys it does not name: a total order
                var total = new ArrayList<AggregateSpec.Order>(spec.orderBy());
                for (var order : total) {
                    if (!all.containsKey(order.by())) {
                        throw new InvalidRequestException("aggregate: cannot order by " + order.by()
                                + ", which is neither a group key nor a measure");
                    }
                }
                for (var name : groups.keySet()) {
                    if (total.stream()
                            .noneMatch(o -> o.by()
                                    .equals(name))) {
                        total.add(new AggregateSpec.Order(name, false));
                    }
                }
                var per = spec.per();
                var names = new ArrayList<>(all.keySet());

                // a key with parameters (a CASE of ranges) goes with its values written in: with parameters, the key
                // written in the GROUP BY would be another expression than the one of the SELECT; on a copy of the
                // settings, which the DSLContext shares with every other query
                var base = ctx.dsl();
                var dsl = groups.values()
                        .stream()
                        .anyMatch(g -> !base.extractBindValues(g)
                                .isEmpty())
                                        ? DSL.using(base.configuration()
                                                .derive(org.jooq.conf.SettingsTools.clone(base.settings())
                                                        .withStatementType(
                                                                org.jooq.conf.StatementType.STATIC_STATEMENT)))
                                        : base;

                // a day or a wall-clock time read as it is (Zoneless): jOOQ's own reading passes it through the JVM's zone
                var query = dsl.select(all.entrySet()
                        .stream()
                        .map(e -> Zoneless.of(e.getValue())
                                .as(e.getKey()))
                        .toList())
                        .from(table)
                        .getQuery();
                ctx.attachJoins(query, table);
                if (spec.where() != null) {
                    var condition = spec.where()
                            .of(table, ctx);
                    if (condition != null) {
                        query.addConditions(condition);
                    }
                }
                query.addGroupBy(groups.values());
                if (spec.having() != null) {
                    query.addHaving(spec.having()
                            .apply(java.util.Collections.unmodifiableMap(all)));
                }

                org.jooq.Select<?> statement;
                if (per.isEmpty()) {
                    for (var order : total) {
                        query.addOrderBy(sortOf(all.get(order.by()), order.desc()));
                    }
                    if (spec.limit() != null) {
                        query.addLimit(spec.limit());
                    }
                    statement = query;
                } else {
                    // the groups numbered within the per keys, in the order, over the grouped rows, then cut
                    var grouped = query.asTable("agg_g");
                    var within = total.stream()
                            .map(o -> sortOf(grouped.field(o.by()), o.desc()))
                            .toList();
                    var partition = per.stream()
                            .map(grouped::field)
                            .toList();
                    var ranked = dsl.select(grouped.fields())
                            .select(DSL.rowNumber()
                                    .over(DSL.partitionBy(partition)
                                            .orderBy(within))
                                    .as("agg_n"))
                            .from(grouped)
                            .asTable("agg_r");
                    statement = dsl.select(names.stream()
                            .map(ranked::field)
                            .toList())
                            .from(ranked)
                            .where(ranked.field("agg_n", Integer.class)
                                    .le(spec.limit()))
                            .orderBy(total.stream()
                                    .map(o -> sortOf(ranked.field(o.by()), o.desc()))
                                    .toList());
                }
                ctx.checkJoins();

                var rows = new ArrayList<AggregateRow>();
                for (var rec : statement.fetch()) {
                    var values = new LinkedHashMap<String, Object>();
                    for (int i = 0; i < names.size(); i++) {
                        values.put(names.get(i), rec.get(i, all.get(names.get(i))
                                .getType()));
                    }
                    rows.add(new AggregateRow(values));
                }
                return rows;
            }
        };
    }

    /** The column of {@code fetchAndCount}'s total, beside each row's JSON. */
    private static final String TOTAL_COLUMN = "_total";

    // :: Aggregates

    /** The caller's conditions, none when it gives none. */
    private static <T> Condition conditionOf(JsonQuery.Conditions<T> where, T table, QueryContext ctx) {
        var condition = where == null ? null : where.of(table, ctx);
        return condition == null ? DSL.noCondition() : condition;
    }

    /** Ascending with the nulls last, descending with the nulls first: the same on every database. */
    private static SortField<?> sortOf(Field<?> field, boolean desc) {
        return desc ? field.desc()
                .nullsFirst()
                : field.asc()
                        .nullsLast();
    }

    /** The expression of a field of the mapping (by name) or of an expression of its table. */
    private Field<?> sourceOf(Measure.Source<T> source, T table, QueryContext ctx) {
        if (source.expression() != null) {
            return source.expression()
                    .of(table, ctx);
        }
        var scalar = this.scalars.get(source.field());
        if (scalar == null) {
            throw new InvalidRequestException("aggregate: " + source.field()
                    + " is not a scalar field of the mapping " + this.tableName);
        }
        return scalar.column()
                .of(table, ctx);
    }

    private static boolean whole(Class<?> type) {
        return type == Integer.class || type == Long.class || type == Short.class || type == Byte.class;
    }

    /** The SQL of a measure, typed as its value reads. */
    @SuppressWarnings({ "unchecked", "rawtypes" })
    private Field<?> measureOf(Measure<T> measure, T table, QueryContext ctx) {
        var filter = measure.where() != null ? measure.where()
                .of(table, ctx) : null;
        var over = measure.over() != null ? sourceOf(measure.over(), table, ctx) : null;
        return switch (measure.function()) {
        case COUNT -> filtered(DSL.count(), filter).coerce(Long.class);
        case COUNT_DISTINCT -> filtered(DSL.countDistinct(over), filter).coerce(Long.class);
        case SUM -> {
            var type = over.getType();
            var sum = filtered(DSL.sum((Field<? extends Number>) over), filter);
            yield rounded(measure, sum, BigDecimal.class.isAssignableFrom(type) ? BigDecimal.class
                    : whole(type) ? Long.class : Double.class);
        }
        case SUM_OF -> {
            var fields = measure.of()
                    .stream()
                    .map(o -> sourceOf(o, table, ctx))
                    .toList();
            Field<BigDecimal> totalOf = null;
            Condition some = null;
            for (var f : fields) {
                var term = DSL.coalesce((Field) f, DSL.inline(0))
                        .cast(BigDecimal.class);
                totalOf = totalOf == null ? term : totalOf.plus(term);
                some = some == null ? f.isNotNull() : some.or(f.isNotNull());
            }
            var where = filter == null ? some : DSL.and(some, filter);
            var kind = fields.stream()
                    .anyMatch(f -> BigDecimal.class.isAssignableFrom(f.getType())) ? BigDecimal.class
                            : fields.stream()
                                    .allMatch(f -> whole(f.getType())) ? Long.class : Double.class;
            yield rounded(measure, DSL.sum(totalOf)
                    .filterWhere(where), kind);
        }
        // over whole numbers as decimals: some databases answer the average of integers as an integer
        case AVG -> rounded(measure, filtered(DSL.avg(whole(over.getType()) ? exact(over, 0)
                : (Field<? extends Number>) over), filter), Double.class);
        case MIN -> filtered(DSL.min(over), filter).coerce((Class) over.getType());
        case MAX -> filtered(DSL.max(over), filter).coerce((Class) over.getType());
        case FIRST, LAST -> {
            // the value of the row with the lowest (highest) by; the rows without one aside
            var by = sourceOf(measure.by(), table, ctx);
            var present = by.isNotNull();
            var where = filter == null ? present : DSL.and(present, filter);
            var sort = measure.function() == Measure.Function.FIRST ? by.asc() : by.desc();
            var values = DSL.arrayAgg((Field) over)
                    .orderBy(sort)
                    .filterWhere(where);
            yield DSL.arrayGet((Field) values, 1)
                    .coerce((Class) over.getType());
        }
        };
    }

    private static <X> Field<X> filtered(org.jooq.AggregateFilterStep<X> function, Condition filter) {
        return filter == null ? function : function.filterWhere(filter);
    }

    /** A sum or an average as it reads, or rounded to the measure's scale ({@code round(x::numeric, n)}). */
    private static Field<?> rounded(Measure<?> measure, Field<?> value, Class<?> kind) {
        if (measure.scale() == null) {
            return value.coerce(kind);
        }
        return DSL.round(exact(value, measure.scale()), measure.scale());
    }

    /**
     * The value as a decimal with room for its places: a {@code DECIMAL} with no scale is a whole number on some
     * databases, and would round before the measure's own rounding.
     */
    private static Field<BigDecimal> exact(Field<?> value, int scale) {
        return value.cast(org.jooq.impl.SQLDataType.DECIMAL(38, Math.max(10, scale)));
    }

    // :: Internal

    private void doParseJson(B bean, JsonReader reader) throws IOException {
        reader.beginObject();
        while (reader.hasNext()) {
            var attrName = reader.nextName();
            var setter = this.fieldSetterMap.get(attrName);
            if (setter != null) {
                setter.accept(bean, reader);
            } else {
                reader.skipValue();
            }
        }
        reader.endObject();
    }

}
