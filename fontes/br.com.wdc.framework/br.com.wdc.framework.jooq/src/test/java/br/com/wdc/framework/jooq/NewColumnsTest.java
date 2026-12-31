package br.com.wdc.framework.jooq;

import static br.com.wdc.framework.jooq.Columns.keyOf;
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
import java.util.LinkedHashMap;
import java.util.Map;

import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.SQLDialect;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.jooq.impl.SQLDataType;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.framework.jooq.ChangedColumnsTest.Owner;
import br.com.wdc.framework.jooq.ChangedColumnsTest.Unit;

/**
 * An insert writes the fields the projection marks and the bean gives a value, and leaves the others to their columns'
 * defaults; on H2, and on PostgreSQL when {@code WDC_TEST_PG_URL} names one.
 */
public class NewColumnsTest {

    // qualified, as a generated table's are: H2 runs a conflict as a MERGE, where a bare name is ambiguous
    private static final Table<Record> UNIT = table(name("NEW_UNIT"));
    private static final Field<Long> ID = field(name("NEW_UNIT", "ID"), SQLDataType.BIGINT);
    private static final Field<String> NAME = field(name("NEW_UNIT", "NAME"), SQLDataType.VARCHAR(40));
    private static final Field<String> NAME_KEY = field(name("NEW_UNIT", "NAME_KEY"), SQLDataType.VARCHAR(40));
    private static final Field<String> CITY = field(name("NEW_UNIT", "CITY"), SQLDataType.VARCHAR(40)
            .defaultValue("nowhere"));
    private static final Field<Integer> GOAL = field(name("NEW_UNIT", "GOAL"), SQLDataType.INTEGER);
    private static final Field<Long> OWNER_ID = field(name("NEW_UNIT", "OWNER_ID"), SQLDataType.BIGINT);
    private static final Field<LocalDateTime> OPENED = field(name("NEW_UNIT", "OPENED"), SQLDataType.LOCALDATETIME(0)
            .asConvertedDataType(new Zoneless.WallClockBinding()));

    private Connection connection;
    private SQLDialect dialect;
    private DSLContext dsl;

    @Before
    public void setUp() throws Exception {
        var pg = System.getenv("WDC_TEST_PG_URL");
        if (pg != null && !pg.isEmpty()) {
            this.connection = DriverManager.getConnection(pg);
            this.dialect = SQLDialect.POSTGRES;
        } else {
            this.connection = DriverManager.getConnection("jdbc:h2:mem:new-columns");
            this.dialect = SQLDialect.H2;
        }
        var plain = DSL.using(this.connection, this.dialect);
        plain.dropTableIfExists(UNIT)
                .execute();
        plain.createTable(UNIT)
                .columns(ID, NAME, NAME_KEY, CITY, GOAL, OWNER_ID, OPENED)
                .primaryKey(ID)
                .execute();
        // as a repository writes: through the guard
        this.dsl = plain.configuration()
                .derive(new DataGuardListener())
                .dsl();
    }

    @After
    public void tearDown() throws Exception {
        DSL.using(this.connection, this.dialect)
                .dropTable(UNIT)
                .execute();
        this.connection.close();
    }

    private Unit full() {
        return new Unit()
                .withId(1L)
                .withName("Downtown")
                .withCity("Springfield")
                .withGoal(10)
                .withOwner(new Owner()
                        .withId(7L));
    }

    private NewColumns<Unit> columnsOf(Unit bean, Unit projection) {
        return NewColumns.of(this.dsl, UNIT, bean, projection)
                .put(ID, bean.id())
                .set(Unit::name, NAME)
                .set(Unit::city, CITY, city -> city == null || city.isBlank() ? null : city.trim())
                .set(Unit::goal, GOAL)
                .set(keyOf(Unit::owner, Owner::id), OWNER_ID);
    }

    private Record row() {
        return DSL.using(this.connection, this.dialect)
                .selectFrom(UNIT)
                .where(ID.eq(1L))
                .fetchOne();
    }

    @Test
    public void withoutAProjection_everyFieldWithAValueGoesIn() {
        assertEquals(1, columnsOf(full(), null).execute());

        var row = row();
        assertEquals("Downtown", row.get(NAME));
        assertEquals("Springfield", row.get(CITY));
        assertEquals(Integer.valueOf(10), row.get(GOAL));
        assertEquals(Long.valueOf(7L), row.get(OWNER_ID));
    }

    @Test
    public void aFieldWithoutAValue_leavesItsColumnToItsDefault() {
        columnsOf(full().withCity(null)
                .withGoal(null), null).execute();

        assertEquals("nowhere", row().get(CITY));
        assertNull(row().get(GOAL));
    }

    @Test
    public void aFieldTheProjectionDoesNotMark_staysOut_whateverValueTheBeanGives() {
        var projection = new Unit()
                .withName("");

        columnsOf(full(), projection).execute();

        var row = row();
        assertEquals("Downtown", row.get(NAME));
        assertEquals("nowhere", row.get(CITY));
        assertNull(row.get(GOAL));
        assertNull(row.get(OWNER_ID));
    }

    @Test
    public void aDerivedGetter_isAppliedToTheProjectionToo() {
        var projection = new Unit()
                .withOwner(new Owner()
                        .withId(0L));

        columnsOf(full(), projection).execute();

        assertEquals(Long.valueOf(7L), row().get(OWNER_ID));
        assertNull(row().get(NAME));
    }

    @Test
    public void aConversion_getsTheNullToo_asInAnUpdate_andMayGiveTheColumnItsValueForNone() {
        NewColumns.of(this.dsl, UNIT, full().withGoal(null), null)
                .put(ID, 1L)
                .set(Unit::goal, GOAL, goal -> goal == null ? 0 : goal)
                .execute();

        assertEquals(Integer.valueOf(0), row().get(GOAL));
    }

    @Test
    public void aNullTheConversionGives_leavesTheColumnOut() {
        columnsOf(full().withCity("   "), null).execute();

        assertEquals("nowhere", row().get(CITY));
    }

    @Test
    public void aConversion_ofAFieldTheProjectionDoesNotMark_neverRuns() {
        NewColumns.of(this.dsl, UNIT, full().withGoal(null), new Unit()
                .withName(""))
                .put(ID, 1L)
                .set(Unit::goal, GOAL, goal -> {
                    throw new AssertionError("not marked");
                })
                .execute();

        assertNull(row().get(GOAL));
    }

    @Test
    public void putAndPutExpression_areTheRepositorysOwn_whateverTheProjectionSays() {
        NewColumns.of(this.dsl, UNIT, full(), new Unit())
                .put(ID, 1L)
                .putExpression(NAME, DSL.upper(DSL.inline("downtown")))
                .put(GOAL, null)
                .set(Unit::goal, GOAL)
                .execute();

        assertEquals("DOWNTOWN", row().get(NAME));
        assertNull(row().get(GOAL));
    }

    @Test
    public void setNull_writesNullIntoAColumnThatHasADefault() {
        columnsOf(full().withCity(null), null).setNull(CITY)
                .execute();

        assertNull(row().get(CITY));
    }

    @Test
    public void setAll_writesTheColumnsAFieldMakes_whenItGoesIn() {
        NewColumns.of(this.dsl, UNIT, full(), null)
                .put(ID, 1L)
                .setAll(Unit::name, NewColumnsTest::nameColumns)
                .execute();

        assertEquals("Downtown", row().get(NAME));
        assertEquals("downtown", row().get(NAME_KEY));

        assertFalse(NewColumns.of(this.dsl, UNIT, full(), new Unit())
                .carries(Unit::name));
        assertTrue(NewColumns.of(this.dsl, UNIT, full().withName(null), null)
                .marks(Unit::name));
        assertFalse(NewColumns.of(this.dsl, UNIT, full().withName(null), null)
                .carries(Unit::name));
    }

    @Test
    public void setAll_takesValuesOnly() {
        var columns = NewColumns.of(this.dsl, UNIT, full(), null);

        assertThrows(IllegalArgumentException.class, () -> columns.setAll(Unit::name,
                name -> Map.of(NAME, DSL.upper(NAME))));
    }

    @Test
    public void noPartOfAQuery_isAValue_whereverItIsGiven() {
        var columns = NewColumns.of(this.dsl, UNIT, full(), null);
        // a column with no type takes any object: an expression would be bound as one
        Field<Object> untyped = field(name("NEW_UNIT", "CITY"));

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
    public void setAll_getsTheNullToo_forARequiredValueForNone() {
        NewColumns.of(this.dsl, UNIT, full().withName(null), null)
                .put(ID, 1L)
                .setAll(Unit::name, name -> nameColumns(name == null ? "" : name))
                .execute();

        assertEquals("", row().get(NAME));
        assertEquals("", row().get(NAME_KEY));
    }

    private static Map<Field<?>, Object> nameColumns(String name) {
        var columns = new LinkedHashMap<Field<?>, Object>();
        columns.put(NAME, name);
        columns.put(NAME_KEY, name.toLowerCase());
        return columns;
    }

    @Test
    public void aMoment_isWrittenCutAtItsColumnsDigits_neverRoundedIntoTheNextDay() {
        NewColumns.of(this.dsl, UNIT, full(), null)
                .put(ID, 1L)
                .put(OPENED, LocalDateTime.of(2026, 12, 30, 23, 59, 59, 700_000_000))
                .execute();

        assertEquals(LocalDateTime.of(2026, 12, 30, 23, 59, 59), DSL.using(this.connection, this.dialect)
                .select(OPENED)
                .from(UNIT)
                .where(ID.eq(1L))
                .fetchOne(OPENED));
    }

    @Test
    public void theInsert_takesWhatFollowsIt_returningAndAConflict() {
        var inserted = columnsOf(full(), null).insert()
                .returning(ID)
                .fetchOne();
        assertEquals(Long.valueOf(1L), inserted.get(ID));

        assertEquals(0, columnsOf(full().withName("Uptown"), null).insert()
                .onConflict(ID)
                .doNothing()
                .execute());
        assertEquals("Downtown", row().get(NAME));
    }

    @Test
    public void aValueNoColumnHolds_isRefusedByTheGuard() {
        var columns = columnsOf(full().withName("half \uD800 a pair"), null);

        assertThrows(InvalidRequestException.class, columns::execute);
        assertTrue(DSL.using(this.connection, this.dialect)
                .fetchCount(UNIT) == 0);
    }
}
