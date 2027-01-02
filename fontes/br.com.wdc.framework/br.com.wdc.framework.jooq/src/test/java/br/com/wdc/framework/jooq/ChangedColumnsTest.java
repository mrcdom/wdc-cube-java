package br.com.wdc.framework.jooq;

import static br.com.wdc.framework.jooq.Columns.keyOf;
import static br.com.wdc.framework.jooq.Columns.keysOf;
import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.table;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

import org.jooq.DSLContext;
import org.jooq.ExecuteContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.SQLDialect;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.DefaultExecuteListener;
import org.jooq.impl.SQLDataType;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.domain.exception.InvalidRequestException;

/**
 * An update sets only the columns whose fields changed, and goes out only when it sets one; on H2, and on PostgreSQL
 * when {@code WDC_TEST_PG_URL} names one.
 */
public class ChangedColumnsTest {

    static final class Unit {
        private Long id;
        private String name;
        private String city;
        private Integer goal;
        private Owner owner;
        private List<Owner> partners;

        Long id() {
            return id;
        }

        Unit withId(Long v) {
            this.id = v;
            return this;
        }

        String name() {
            return name;
        }

        Unit withName(String v) {
            this.name = v;
            return this;
        }

        String city() {
            return city;
        }

        Unit withCity(String v) {
            this.city = v;
            return this;
        }

        Integer goal() {
            return goal;
        }

        Unit withGoal(Integer v) {
            this.goal = v;
            return this;
        }

        Owner owner() {
            return owner;
        }

        Unit withOwner(Owner v) {
            this.owner = v;
            return this;
        }

        List<Owner> partners() {
            return partners;
        }

        Unit withPartners(List<Owner> v) {
            this.partners = v;
            return this;
        }
    }

    static final class Owner {
        private Long id;
        private List<Unit> units;

        Long id() {
            return id;
        }

        Owner withId(Long v) {
            this.id = v;
            return this;
        }

        List<Unit> units() {
            return units;
        }

        Owner withUnits(List<Unit> v) {
            this.units = v;
            return this;
        }
    }

    private static final Table<Record> UNIT = table(name("UNIT"));
    private static final Field<Long> ID = field(name("ID"), SQLDataType.BIGINT);
    private static final Field<String> NAME = field(name("NAME"), SQLDataType.VARCHAR(40));
    private static final Field<String> NAME_KEY = field(name("NAME_KEY"), SQLDataType.VARCHAR(40));
    private static final Field<String> CITY = field(name("CITY"), SQLDataType.VARCHAR(40));
    private static final Field<Integer> GOAL = field(name("GOAL"), SQLDataType.INTEGER);
    private static final Field<Long> OWNER_ID = field(name("OWNER_ID"), SQLDataType.BIGINT);
    private static final Field<LocalDateTime> OPENED = field(name("OPENED"), SQLDataType.LOCALDATETIME(0)
            .asConvertedDataType(new Zoneless.WallClockBinding()));

    private Connection connection;
    private SQLDialect dialect;
    private DSLContext dsl;
    private final List<String> updates = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        var pg = System.getenv("WDC_TEST_PG_URL");
        if (pg != null && !pg.isEmpty()) {
            this.connection = DriverManager.getConnection(pg);
            this.dialect = SQLDialect.POSTGRES;
        } else {
            this.connection = DriverManager.getConnection("jdbc:h2:mem:changed-columns");
            this.dialect = SQLDialect.H2;
        }
        var plain = DSL.using(this.connection, this.dialect);
        plain.dropTableIfExists(UNIT)
                .execute();
        plain.createTable(UNIT)
                .columns(ID, NAME, NAME_KEY, CITY, GOAL, OWNER_ID, OPENED)
                .execute();
        plain.insertInto(UNIT, ID, NAME, NAME_KEY, CITY, GOAL, OWNER_ID)
                .values(1L, "Downtown", "downtown", "Springfield", 10, 7L)
                .execute();
        // as a repository writes: through the guard
        this.dsl = plain.configuration()
                .derive(new DataGuardListener(), new DefaultExecuteListener() {
                    @Override
                    public void executeStart(ExecuteContext ctx) {
                        if (ctx.sql().startsWith("update")) {
                            ChangedColumnsTest.this.updates.add(ctx.sql());
                        }
                    }
                })
                .dsl();
    }

    @After
    public void tearDown() throws Exception {
        DSL.using(this.connection, this.dialect)
                .dropTable(UNIT)
                .execute();
        this.connection.close();
    }

    private Unit stored() {
        return new Unit()
                .withId(1L)
                .withName("Downtown")
                .withCity("Springfield")
                .withGoal(10)
                .withOwner(new Owner()
                        .withId(7L));
    }

    private Unit all() {
        return new Unit()
                .withId(0L)
                .withName("")
                .withCity("")
                .withGoal(0)
                .withOwner(new Owner()
                        .withId(0L));
    }

    private Record row() {
        return DSL.using(this.connection, this.dialect)
                .selectFrom(UNIT)
                .where(ID.eq(1L))
                .fetchOne();
    }

    private ChangedColumns<Unit> columnsOf(Unit newBean, Unit oldBean, Unit projection) {
        var columns = ChangedColumns.of(this.dsl, UNIT, newBean, oldBean, projection);
        columns.set(Unit::name, NAME);
        columns.set(Unit::city, CITY, city -> city == null ? null : city.trim());
        columns.setIf(Unit::goal, Objects::nonNull, GOAL);
        columns.set(keyOf(Unit::owner, Owner::id), OWNER_ID);
        return columns;
    }

    @Test
    public void onlyTheColumnsWhoseFieldsChanged_areSet() {
        var newBean = stored().withCity("  Shelbyville ");
        var columns = columnsOf(newBean, stored(), all());

        assertTrue(columns.execute(ID.eq(1L)));

        assertEquals(1, this.updates.size());
        var sql = this.updates.get(0);
        assertTrue(sql, sql.contains("\"CITY\""));
        assertFalse(sql, sql.contains("\"NAME\""));
        assertFalse(sql, sql.contains("\"GOAL\""));
        assertFalse(sql, sql.contains("\"OWNER_ID\""));
        assertEquals("Shelbyville", row().get(CITY));
    }

    @Test
    public void nothingChanged_sendsNoUpdate() {
        var columns = columnsOf(stored(), stored(), all());

        assertTrue(columns.isEmpty());
        assertFalse(columns.execute(ID.eq(1L)));
        assertTrue(this.updates.isEmpty());
    }

    @Test
    public void aFieldTheProjectionLeavesOut_isNotSet() {
        var newBean = stored().withName("Uptown");
        var projection = all().withName(null);

        assertFalse(columnsOf(newBean, stored(), projection).execute(ID.eq(1L)));
        assertEquals("Downtown", row().get(NAME));
    }

    @Test
    public void withNoOldBean_everyFieldTheProjectionMarks_isSet() {
        var newBean = stored().withName("Uptown");
        var projection = new Unit().withName("");

        assertTrue(columnsOf(newBean, null, projection).execute(ID.eq(1L)));
        var sql = this.updates.get(0);
        assertTrue(sql, sql.contains("\"NAME\""));
        assertFalse(sql, sql.contains("\"CITY\""));
        assertEquals("Uptown", row().get(NAME));
    }

    @Test
    public void aDerivedValue_isComparedAndWrittenAsItIs() {
        var newBean = stored().withOwner(new Owner()
                .withId(9L));

        assertTrue(columnsOf(newBean, stored(), all()).execute(ID.eq(1L)));
        assertEquals(Long.valueOf(9L), row().get(OWNER_ID));
    }

    @Test
    public void aRelatedKey_isComparedByTheKey_andTheProjectionPicksItByTheNestedProjection() {
        // another owner bean of the same key: no change, though the beans are not equal
        assertTrue(columnsOf(stored().withOwner(new Owner()
                .withId(7L)), stored(), all()).isEmpty());
        // a projection that leaves the relation out, or marks it without its key, leaves the column out
        assertTrue(columnsOf(stored().withOwner(null), stored(), all().withOwner(null)).isEmpty());
        assertTrue(columnsOf(stored().withOwner(null), stored(), all().withOwner(new Owner())).isEmpty());
        // the relation gone is a NULL
        assertTrue(columnsOf(stored().withOwner(null), stored(), all()).execute(ID.eq(1L)));
        assertNull(row().get(OWNER_ID));
    }

    @Test
    public void aListOfRelatedEntities_readTwice_isNoChangeByItsKeys() {
        var projection = withPartners(1L);

        // the list itself counts as changed each time it is read: an entity has no equals
        assertTrue(ChangedColumns.of(this.dsl, UNIT, withPartners(1L, 2L), withPartners(1L, 2L), projection)
                .changed(Unit::partners));

        assertFalse(partnersChanged(withPartners(1L, 2L), withPartners(1L, 2L), projection));
        assertTrue(partnersChanged(withPartners(1L), withPartners(1L, 2L), projection));
        assertTrue(partnersChanged(withPartners(2L, 1L), withPartners(1L, 2L), projection));
        assertTrue(partnersChanged(withPartners(), withPartners(1L, 2L), projection));
        // a projection that leaves the relation out
        assertFalse(partnersChanged(withPartners(1L), withPartners(1L, 2L), new Unit()));
    }

    private boolean partnersChanged(Unit newBean, Unit oldBean, Unit projection) {
        return ChangedColumns.of(this.dsl, UNIT, newBean, oldBean, projection)
                .changed(keysOf(Unit::partners, Owner::id));
    }

    private static Unit withPartners(Long... ids) {
        return new Unit()
                .withPartners(Stream.of(ids)
                        .map(id -> new Owner()
                                .withId(id))
                        .toList());
    }

    @Test
    public void aValueTheConditionRefuses_isNotSet() {
        var newBean = stored().withGoal(null);
        var columns = ChangedColumns.of(this.dsl, UNIT, newBean, stored(), all());

        assertFalse(columns.setIf(Unit::goal, Objects::nonNull, GOAL));
        assertTrue(columns.changed(Unit::goal));
        assertFalse(columns.execute(ID.eq(1L)));
        assertEquals(Integer.valueOf(10), row().get(GOAL));
    }

    @Test
    public void aFieldWrittenInSeveralColumns_setsThemAll() {
        var newBean = stored().withName("Uptown");
        var columns = ChangedColumns.of(this.dsl, UNIT, newBean, stored(), all());

        assertTrue(columns.setAll(Unit::name, name -> {
            var written = new LinkedHashMap<Field<?>, Object>();
            written.put(NAME, name);
            written.put(NAME_KEY, name == null ? null : name.toLowerCase());
            return written;
        }));
        assertTrue(columns.execute(ID.eq(1L)));
        assertEquals("Uptown", row().get(NAME));
        assertEquals("uptown", row().get(NAME_KEY));
    }

    @Test
    public void aFieldWrittenInSeveralColumns_takesValuesOnly() {
        var columns = ChangedColumns.of(this.dsl, UNIT, stored().withName("Uptown"), stored(), all());

        var failure = assertThrows(IllegalArgumentException.class, () -> columns.setAll(Unit::name,
                name -> Map.of(NAME, DSL.upper(NAME))));
        assertTrue(failure.getMessage(), failure.getMessage()
                .contains("putExpression"));
    }

    @Test
    public void noPartOfAQuery_isAValue_whereverItIsGiven() {
        var columns = ChangedColumns.of(this.dsl, UNIT, stored().withName("Uptown"), stored(), all());
        // a column with no type takes any object: an expression would be bound as one
        Field<Object> untyped = field(name("UNIT", "CITY"));

        for (Runnable given : new Runnable[] {
                () -> columns.setAll(Unit::name, name -> Map.of(NAME, DSL.select(DSL.inline("x")))),
                () -> columns.put(untyped, DSL.upper(NAME)),
                () -> columns.put(untyped, DSL.val("x")) }) {
            var failure = assertThrows(IllegalArgumentException.class, given::run);
            assertTrue(failure.getMessage(), failure.getMessage()
                    .contains("putExpression"));
        }
    }

    @Test
    public void aConversion_runsOnlyForAColumnThatIsSet() {
        var converted = new ArrayList<String>();
        var columns = ChangedColumns.of(this.dsl, UNIT, stored(), stored(), all());

        assertFalse(columns.set(Unit::city, CITY, city -> {
            converted.add(city);
            return city;
        }));
        assertTrue(converted.isEmpty());
    }

    @Test
    public void aRuleOfItsOwn_putsAnExpression() {
        var columns = ChangedColumns.of(this.dsl, UNIT, stored(), stored(), all());

        columns.putExpression(GOAL, GOAL.plus(5));
        columns.put(CITY, "Ogdenville");
        assertTrue(columns.execute(ID.eq(1L)));
        assertEquals(Integer.valueOf(15), row().get(GOAL));
        assertEquals("Ogdenville", row().get(CITY));
    }

    @Test
    public void aConversion_receivesANullToo_andMayGiveTheColumnsDefault() {
        var columns = ChangedColumns.of(this.dsl, UNIT, stored().withCity(null), stored(), all());

        assertTrue(columns.set(Unit::city, CITY, city -> city == null ? "nowhere" : city));
        columns.put(NAME_KEY, null);
        assertTrue(columns.execute(ID.eq(1L)));
        assertEquals("nowhere", row().get(CITY));
        assertNull(row().get(NAME_KEY));
    }

    @Test
    public void aMoment_isWrittenCutAtItsColumnsDigits_neverRoundedIntoTheNextDay() {
        var columns = ChangedColumns.of(this.dsl, UNIT, stored(), stored(), all());

        columns.put(OPENED, LocalDateTime.of(2026, 12, 30, 23, 59, 59, 700_000_000));
        assertTrue(columns.execute(ID.eq(1L)));
        assertEquals(LocalDateTime.of(2026, 12, 30, 23, 59, 59), DSL.using(this.connection, this.dialect)
                .select(OPENED)
                .from(UNIT)
                .where(ID.eq(1L))
                .fetchOne(OPENED));
    }

    @Test
    public void aValueNoColumnHolds_isRefusedByTheGuard() {
        var columns = columnsOf(stored().withName("half \uD800 a pair"), stored(), all());

        assertThrows(InvalidRequestException.class, () -> columns.execute(ID.eq(1L)));
        assertEquals("Downtown", row().get(NAME));
    }

    @Test
    public void noRowPicked_answersFalse() {
        var columns = columnsOf(stored().withName("Uptown"), stored(), all());

        assertFalse(columns.execute(ID.eq(2L)));
    }
}
