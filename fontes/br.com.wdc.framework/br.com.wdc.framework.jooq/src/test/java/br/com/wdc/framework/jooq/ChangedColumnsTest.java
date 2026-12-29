package br.com.wdc.framework.jooq;

import static org.jooq.impl.DSL.field;
import static org.jooq.impl.DSL.name;
import static org.jooq.impl.DSL.table;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.sql.DriverManager;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Objects;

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

/** An update sets only the columns whose fields changed, and goes out only when it sets one. */
public class ChangedColumnsTest {

    static final class Unit {
        private Long id;
        private String name;
        private String city;
        private Integer goal;
        private Owner owner;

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
    }

    static final class Owner {
        private Long id;

        Long id() {
            return id;
        }

        Owner withId(Long v) {
            this.id = v;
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

    private Connection connection;
    private DSLContext dsl;
    private final List<String> updates = new ArrayList<>();

    @Before
    public void setUp() throws Exception {
        this.connection = DriverManager.getConnection("jdbc:h2:mem:changed-columns");
        var plain = DSL.using(this.connection, SQLDialect.H2);
        plain.createTable(UNIT)
                .columns(ID, NAME, NAME_KEY, CITY, GOAL, OWNER_ID)
                .execute();
        plain.insertInto(UNIT, ID, NAME, NAME_KEY, CITY, GOAL, OWNER_ID)
                .values(1L, "Downtown", "downtown", "Springfield", 10, 7L)
                .execute();
        this.dsl = plain.configuration()
                .derive(new DefaultExecuteListener() {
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
        DSL.using(this.connection, SQLDialect.H2)
                .dropTable(UNIT)
                .execute();
        this.connection.close();
    }

    private static Long ownerIdOf(Unit unit) {
        return unit.owner() == null ? null : unit.owner().id();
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
        return DSL.using(this.connection, SQLDialect.H2)
                .selectFrom(UNIT)
                .where(ID.eq(1L))
                .fetchOne();
    }

    private ChangedColumns<Unit> columnsOf(Unit newBean, Unit oldBean, Unit projection) {
        var columns = ChangedColumns.of(this.dsl, UNIT, newBean, oldBean, projection);
        columns.set(Unit::name, NAME);
        columns.set(Unit::city, CITY, city -> city == null ? null : city.trim());
        columns.setIf(Unit::goal, Objects::nonNull, GOAL);
        columns.set(ChangedColumnsTest::ownerIdOf, OWNER_ID);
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

        columns.put(GOAL, GOAL.plus(5));
        columns.put(CITY, "Ogdenville");
        assertTrue(columns.execute(ID.eq(1L)));
        assertEquals(Integer.valueOf(15), row().get(GOAL));
        assertEquals("Ogdenville", row().get(CITY));
    }

    @Test
    public void noRowPicked_answersFalse() {
        var columns = columnsOf(stored().withName("Uptown"), stored(), all());

        assertFalse(columns.execute(ID.eq(2L)));
    }
}
