package br.com.wdc.framework.jooq.parity;

import static org.jooq.impl.DSL.unquotedName;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.SQLDialect;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;

import br.com.wdc.framework.domain.repository.QueryAmbient;
import br.com.wdc.framework.jooq.FoldedText;
import br.com.wdc.framework.jooq.JsonJoin;
import br.com.wdc.framework.jooq.JsonQuery;
import br.com.wdc.framework.jooq.JsonQueryBuilder;
import br.com.wdc.framework.jooq.QueryContext;

/**
 * A small database of pets and their owners, on a scratch H2 in memory, or on PostgreSQL when
 * {@code WDC_TEST_PG_URL} names one ({@code jdbc:postgresql://localhost:5432/test?user=…&password=…}): its tables are
 * made again for each test.
 */
final class PetDatabase implements AutoCloseable {

    /** The language a query reads the translated names in. */
    record Ambient(String locale) implements QueryAmbient {
    }

    static final class Pet {
        private Long id;
        private String name;
        private String species;
        private String city;
        private BigDecimal weight;
        private Integer age;
        private Long ownerId;
        private String ownerName;
        private LocalDate born;
        private LocalDateTime seen;
        private LocalTime fed;
        private Owner owner;

        Owner owner() {
            return owner;
        }

        Pet withOwner(Owner v) {
            this.owner = v;
            return this;
        }

        LocalTime fed() {
            return fed;
        }

        Pet withFed(LocalTime v) {
            this.fed = v;
            return this;
        }

        LocalDate born() {
            return born;
        }

        Pet withBorn(LocalDate v) {
            this.born = v;
            return this;
        }

        LocalDateTime seen() {
            return seen;
        }

        Pet withSeen(LocalDateTime v) {
            this.seen = v;
            return this;
        }

        Long id() {
            return id;
        }

        Pet withId(Long v) {
            this.id = v;
            return this;
        }

        String name() {
            return name;
        }

        Pet withName(String v) {
            this.name = v;
            return this;
        }

        String species() {
            return species;
        }

        Pet withSpecies(String v) {
            this.species = v;
            return this;
        }

        String city() {
            return city;
        }

        Pet withCity(String v) {
            this.city = v;
            return this;
        }

        BigDecimal weight() {
            return weight;
        }

        Pet withWeight(BigDecimal v) {
            this.weight = v;
            return this;
        }

        Integer age() {
            return age;
        }

        Pet withAge(Integer v) {
            this.age = v;
            return this;
        }

        Long ownerId() {
            return ownerId;
        }

        Pet withOwnerId(Long v) {
            this.ownerId = v;
            return this;
        }

        String ownerName() {
            return ownerName;
        }

        Pet withOwnerName(String v) {
            this.ownerName = v;
            return this;
        }
    }

    static final class Owner {
        private Long id;
        private String name;

        Long id() {
            return id;
        }

        Owner withId(Long v) {
            this.id = v;
            return this;
        }

        String name() {
            return name;
        }

        Owner withName(String v) {
            this.name = v;
            return this;
        }
    }

    static Table<Record> pet(String alias) {
        return DSL.table(unquotedName("pet"))
                .as(unquotedName(alias));
    }

    static <X> Field<X> col(Table<?> table, String column, Class<X> type) {
        return DSL.field(unquotedName(table.getName(), column), type);
    }

    /** The name in the query's language: {@code COALESCE(NULLIF(name_pt, ''), name)} in pt-BR. */
    static Field<String> translatedName(Table<?> t, QueryContext ctx) {
        var base = col(t, "name", String.class);
        if ("pt-BR".equals(ctx.ambient(Ambient.class)
                .locale())) {
            return DSL.coalesce(DSL.nullif(col(t, "name_pt", String.class), ""), base);
        }
        return base;
    }

    /** The owner of the pet's row, joined on demand. */
    static final JsonJoin<Table<Record>, Table<Record>> OWNER = new JsonJoin<>("owner", (t, ctx, alias) -> {
        var o = DSL.table(unquotedName("owner"))
                .as(unquotedName(alias));
        return new JsonJoin.Spec<>(o, col(o, "id", Long.class).eq(col(t, "owner_id", Long.class)));
    });

    final DSLContext dsl;
    private final Connection connection;
    final JsonQuery<Pet, Table<Record>> query;

    // @formatter:off
    JsonQuery<Owner, Table<Record>> ownerMapping() {
        return new JsonQueryBuilder<Owner, Table<Record>>()
                .setAlias("o")
                .setBeanFactory(Owner::new)
                .setTableFactory(alias -> DSL.table(unquotedName("owner")).as(unquotedName(alias)))
                .setDSLContextSupplier(() -> dsl)
                .addI64("id", o -> o.id(), (o, v) -> o.withId(v), t -> col(t, "id", Long.class))
                .addStr("name", o -> o.name(), (o, v) -> o.withName(v), t -> col(t, "name", String.class))
                .build();
    }

    private JsonQuery<Pet, Table<Record>> mapping() {
        var owners = ownerMapping();
        return new JsonQueryBuilder<Pet, Table<Record>>()
                .setAlias("p")
                .setBeanFactory(Pet::new)
                .setTableFactory(PetDatabase::pet)
                .setDSLContextSupplier(() -> dsl)
                .addI64("id", p -> p.id(), (p, v) -> p.withId(v), t -> col(t, "id", Long.class))
                .addStr("name", p -> p.name(), (p, v) -> p.withName(v), (t, ctx) -> ctx.hasAmbient()
                        ? translatedName(t, ctx) : col(t, "name", String.class))
                .addStr("species", p -> p.species(), (p, v) -> p.withSpecies(v), t -> col(t, "species", String.class))
                .addStr("city", p -> p.city(), (p, v) -> p.withCity(v), t -> col(t, "city", String.class))
                .addDec("weight", p -> p.weight(), (p, v) -> p.withWeight(v), t -> col(t, "weight", BigDecimal.class))
                .addI32("age", p -> p.age(), (p, v) -> p.withAge(v), t -> col(t, "age", Integer.class))
                .addI64("ownerId", p -> p.ownerId(), (p, v) -> p.withOwnerId(v), t -> col(t, "owner_id", Long.class))
                .addStr("ownerName", p -> p.ownerName(), (p, v) -> p.withOwnerName(v),
                        (t, ctx) -> col(ctx.join(t, OWNER), "name", String.class))
                .addDay("born", p -> p.born(), (p, v) -> p.withBorn(v), t -> col(t, "born", LocalDate.class))
                .addLdt("seen", p -> p.seen(), (p, v) -> p.withSeen(v), t -> col(t, "seen", LocalDateTime.class))
                .addTim("fed", p -> p.fed(), (p, v) -> p.withFed(v), t -> col(t, "fed", LocalTime.class))
                .addBeanField("owner", p -> p.owner(), (p, v) -> p.withOwner(v), owners, cq -> cq.dsl()
                        .where(col(cq.getChildTable(), "id", Long.class)
                                .eq(col(cq.getSuperTable(), "owner_id", Long.class))),
                        key -> key.addI64("id", t -> col(t, "owner_id", Long.class)))
                .build();
    }
    // @formatter:on

    /** Whether the tests run on PostgreSQL. */
    static boolean onPostgres() {
        var url = System.getenv("WDC_TEST_PG_URL");
        return url != null && !url.isEmpty();
    }

    PetDatabase() throws SQLException {
        if (onPostgres()) {
            this.connection = DriverManager.getConnection(System.getenv("WDC_TEST_PG_URL"));
            this.dsl = DSL.using(connection, SQLDialect.POSTGRES);
        } else {
            this.connection = DriverManager.getConnection("jdbc:h2:mem:pets" + System.nanoTime() + ";DB_CLOSE_DELAY=-1");
            this.dsl = DSL.using(connection, SQLDialect.H2);
        }
        for (var step : FoldedText.migration(dsl)
                .steps()) {
            step.work()
                    .run();
        }
        dsl.dropTableIfExists(unquotedName("pet"))
                .execute();
        dsl.dropTableIfExists(unquotedName("owner"))
                .execute();
        dsl.createTable(unquotedName("owner"))
                .column(unquotedName("id"), SQLDataType.BIGINT.notNull())
                .column(unquotedName("name"), SQLDataType.VARCHAR(100))
                .primaryKey(unquotedName("id"))
                .execute();
        dsl.createTable(unquotedName("pet"))
                .column(unquotedName("id"), SQLDataType.BIGINT.notNull())
                .column(unquotedName("name"), SQLDataType.VARCHAR(100))
                .column(unquotedName("name_pt"), SQLDataType.VARCHAR(100))
                .column(unquotedName("species"), SQLDataType.VARCHAR(30))
                .column(unquotedName("city"), SQLDataType.VARCHAR(60))
                .column(unquotedName("weight"), SQLDataType.NUMERIC(10, 2))
                .column(unquotedName("age"), SQLDataType.INTEGER)
                .column(unquotedName("born"), SQLDataType.DATE)
                .column(unquotedName("seen"), SQLDataType.LOCALDATETIME(6))
                .column(unquotedName("fed"), SQLDataType.LOCALTIME(6))
                .column(unquotedName("owner_id"), SQLDataType.BIGINT)
                .primaryKey(unquotedName("id"))
                .execute();
        if (onPostgres()) {
            FoldedText.foldIndex(dsl, "ix_pet_city_fold", "pet", "city")
                    .work()
                    .run();
            FoldedText.wordsIndex(dsl, "ix_pet_name_words", "pet", "name")
                    .work()
                    .run();
        }
        owner(1, "Zélia");
        owner(2, "Ana");
        owner(3, "Bruno");
        pet(1, "Rex", "", "dog", "São Paulo", "30.50", 5, "2020-03-01", 1L);
        pet(2, "Mittens", "Luvinhas", "cat", "SÃO PAULO", "4.20", 3, "2022-01-10", 2L);
        pet(3, "Farmácia São José", null, "dog", "Sorocaba", "12.00", 8, "2017-07-15", 2L);
        pet(4, "Bubbles", "Bolhas", "fish", null, "0.10", 1, null, 3L);
        pet(5, "Straße", null, "cat", "São José dos Campos", "5.75", 7, "2018-11-30", null);
        pet(6, "Thor", null, "dog", "Santos", "25.00", null, "2019-05-05", 1L);
        this.query = mapping();
    }

    private void owner(long id, String name) {
        dsl.insertInto(DSL.table(unquotedName("owner")))
                .columns(DSL.field(unquotedName("id")), DSL.field(unquotedName("name")))
                .values(id, name)
                .execute();
    }

    private void pet(long id, String name, String namePt, String species, String city, String weight, Integer age,
            String born, Long owner) {
        dsl.insertInto(DSL.table(unquotedName("pet")))
                .columns(List.of(DSL.field(unquotedName("id")), DSL.field(unquotedName("name")),
                        DSL.field(unquotedName("name_pt")), DSL.field(unquotedName("species")),
                        DSL.field(unquotedName("city")), DSL.field(unquotedName("weight")),
                        DSL.field(unquotedName("age")), DSL.field(unquotedName("born")),
                        DSL.field(unquotedName("seen")), DSL.field(unquotedName("fed")),
                        DSL.field(unquotedName("owner_id"))))
                .values(id, name, namePt, species, city, new BigDecimal(weight), age,
                        born == null ? null : LocalDate.parse(born), seenOf(id, born), fedOf(id, born), owner)
                .execute();
    }

    /** When a pet was last seen: its birth day at 09:30:15 and a few microseconds, or never. */
    static LocalDateTime seenOf(long id, String born) {
        return born == null ? null : LocalDate.parse(born)
                .atTime(9, 30, 15, (int) id * 1_000);
    }

    /** When a pet is fed: at 7 plus its id, half past, and a few microseconds; never for one with no birth day. */
    static LocalTime fedOf(long id, String born) {
        return born == null ? null : LocalTime.of(7 + (int) id, 30, 15, (int) id * 1_000);
    }

    /** The pets' conditions for a species, or every pet. */
    static JsonQuery.Conditions<Table<Record>> species(String species) {
        return (t, ctx) -> species == null ? DSL.noCondition() : col(t, "species", String.class).eq(species);
    }

    static Condition none() {
        return DSL.noCondition();
    }

    @Override
    public void close() throws SQLException {
        if (onPostgres()) {
            dsl.dropTableIfExists(unquotedName("pet"))
                    .execute();
            dsl.dropTableIfExists(unquotedName("owner"))
                    .execute();
        }
        connection.close();
    }
}
