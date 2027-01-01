package br.com.wdc.framework.jooq.parity;

import static br.com.wdc.framework.jooq.parity.PetDatabase.col;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.jooq.impl.DSL.unquotedName;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.SQLDataType;
import org.jooq.impl.DSL;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.domain.criteria.ComparableCriterion;
import br.com.wdc.framework.domain.criteria.Criteria;
import br.com.wdc.framework.domain.criteria.Criterion;
import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.framework.domain.repository.DistinctValues;
import br.com.wdc.framework.jooq.AggregateSpec;
import br.com.wdc.framework.jooq.CriterionTranslator;
import br.com.wdc.framework.jooq.DataGuardListener;
import br.com.wdc.framework.jooq.Zoneless;
import br.com.wdc.framework.jooq.Measure;
import br.com.wdc.framework.jooq.parity.PetDatabase.Pet;

/**
 * A DATE read as {@link LocalDate} ({@code addDay}), a TIMESTAMP as {@link LocalDateTime} ({@code addLdt}) and a TIME as
 * {@link LocalTime} ({@code addTim}).
 */
public class DatesTest {

    private PetDatabase db;

    @Before
    public void open() throws Exception {
        db = new PetDatabase();
    }

    @After
    public void close() throws Exception {
        db.close();
    }

    private static final class BornCriteria implements Criteria {
        final ComparableCriterion<BornCriteria, LocalDate> born = new ComparableCriterion<>(this, "born");
        final ComparableCriterion<BornCriteria, LocalTime> fed = new ComparableCriterion<>(this, "fed");

        @Override
        public List<Criterion<?, ?>> criterions() {
            return List.of(born, fed);
        }

        @Override
        public List<BornCriteria> anyOf() {
            return List.of();
        }

        org.jooq.Condition apply(Table<Record> t) {
            return CriterionTranslator.and(List.of(
                    orNone(CriterionTranslator.translate(col(t, "born", LocalDate.class), born)),
                    orNone(CriterionTranslator.translate(col(t, "fed", LocalTime.class), fed))));
        }

        private static org.jooq.Condition orNone(org.jooq.Condition c) {
            return c == null ? DSL.noCondition() : c;
        }
    }

    private List<Pet> byId() {
        return db.query.fetchToList(null, (t, q, ctx) -> q.orderBy(col(t, "id", Long.class).asc()));
    }

    @Test
    public void aDateAndATimestamp_readBackExactly() {
        var pets = byId();
        assertEquals(LocalDate.of(2020, 3, 1), pets.get(0)
                .born());
        assertEquals(LocalDateTime.of(2020, 3, 1, 9, 30, 15, 1_000), pets.get(0)
                .seen());
        assertEquals(LocalDateTime.of(2018, 11, 30, 9, 30, 15, 5_000), pets.get(4)
                .seen());
        assertNull(pets.get(3)
                .born());
        assertNull(pets.get(3)
                .seen());
    }

    @Test
    public void aProjection_readsOnlyTheDate() {
        var prj = new Pet().withId(0L)
                .withBorn(LocalDate.MIN);
        var pets = db.query.fetchToList(prj, (t, q, ctx) -> q.orderBy(col(t, "id", Long.class).asc()));
        assertEquals(LocalDate.of(2022, 1, 10), pets.get(1)
                .born());
        assertNull(pets.get(1)
                .seen());
        assertNull(pets.get(1)
                .name());
    }

    @Test
    public void aComparableCriterionOfADay_comparesWithTheDateColumn() {
        var criteria = new BornCriteria();
        criteria.born.between(LocalDate.of(2018, 1, 1), LocalDate.of(2020, 3, 1));
        var pets = db.query.fetchToList(null, (t, q, ctx) -> q.where(criteria.apply(t))
                .orderBy(col(t, "id", Long.class).asc()));
        assertEquals(List.of(1L, 5L, 6L), pets.stream()
                .map(Pet::id)
                .toList());

        var after = new BornCriteria();
        after.born.gt(LocalDate.of(2020, 3, 1));
        assertEquals(1, db.query.fetchAndCount(null, (t, ctx) -> after.apply(t), null, 0, 10)
                .totalItems());
    }

    @Test
    public void fetchAndCount_readsTheDates() {
        var counted = db.query.fetchAndCount(null, PetDatabase.species("cat"),
                (t, ctx) -> List.of(col(t, "born", LocalDate.class).asc()), 0, 1);
        assertEquals(2, counted.totalItems());
        assertEquals(LocalDate.of(2018, 11, 30), counted.items()
                .get(0)
                .born());
    }

    @Test
    public void anAggregate_groupsByADateAndMeasuresItsMinAndMax() {
        var rows = db.query.aggregate(new AggregateSpec<Table<Record>>()
                .groupBy("species", "species")
                .measure("oldest", Measure.min("born"))
                .measure("youngest", Measure.max("born"))
                .measure("lastSeen", Measure.max("seen"))
                .orderBy("species"));
        var dogs = rows.get(1);
        assertEquals("dog", dogs.get("species"));
        assertEquals(LocalDate.of(2017, 7, 15), dogs.get("oldest", LocalDate.class));
        assertEquals(LocalDate.of(2020, 3, 1), dogs.get("youngest", LocalDate.class));
        assertEquals(LocalDateTime.of(2020, 3, 1, 9, 30, 15, 1_000), dogs.get("lastSeen", LocalDateTime.class));

        var byDay = db.query.aggregate(new AggregateSpec<Table<Record>>()
                .groupBy("born", "born")
                .measure("pets", Measure.count())
                .orderBy("born"));
        assertEquals(LocalDate.of(2017, 7, 15), byDay.get(0)
                .get("born", LocalDate.class));
        assertNull(byDay.get(byDay.size() - 1)
                .get("born"));
    }

    @Test
    public void distinctValues_ofADate_areDays() {
        var values = db.query.distinctValues("born", PetDatabase.species("dog"), DistinctValues.Options.limit(10));
        assertEquals(List.of(LocalDate.of(2017, 7, 15), LocalDate.of(2019, 5, 5), LocalDate.of(2020, 3, 1)),
                values.values()
                        .stream()
                        .map(DistinctValues.Value::value)
                        .toList());
    }

    @Test
    public void aTimeOfDay_readsBackExactly() {
        var pets = byId();
        assertEquals(LocalTime.of(8, 30, 15, 1_000), pets.get(0)
                .fed());
        assertEquals(LocalTime.of(13, 30, 15, 6_000), pets.get(5)
                .fed());
        assertNull(pets.get(3)
                .fed());

        var prj = new Pet().withId(0L)
                .withFed(LocalTime.MIN);
        var only = db.query.fetchToList(prj, (t, q, ctx) -> q.orderBy(col(t, "id", Long.class).asc()));
        assertEquals(LocalTime.of(9, 30, 15, 2_000), only.get(1)
                .fed());
        assertNull(only.get(1)
                .born());
    }

    @Test
    public void aComparableCriterionOfATime_comparesWithTheTimeColumn() {
        var criteria = new BornCriteria();
        criteria.fed.between(LocalTime.of(9, 0), LocalTime.of(12, 0));
        var pets = db.query.fetchToList(null, (t, q, ctx) -> q.where(criteria.apply(t))
                .orderBy(col(t, "id", Long.class).asc()));
        assertEquals(List.of(2L, 3L), pets.stream()
                .map(Pet::id)
                .toList());

        var late = new BornCriteria();
        late.fed.ge(LocalTime.of(12, 0));
        var counted = db.query.fetchAndCount(null, (t, ctx) -> late.apply(t),
                (t, ctx) -> List.of(col(t, "fed", LocalTime.class).asc()), 0, 1);
        assertEquals(2, counted.totalItems());
        assertEquals(LocalTime.of(12, 30, 15, 5_000), counted.items()
                .get(0)
                .fed());
    }

    @Test
    public void anAggregateAndTheDistinctValues_readTimes() {
        var rows = db.query.aggregate(new AggregateSpec<Table<Record>>()
                .groupBy("species", "species")
                .measure("first", Measure.min("fed"))
                .measure("last", Measure.max("fed"))
                .orderBy("species"));
        var cats = rows.get(0);
        assertEquals("cat", cats.get("species"));
        assertEquals(LocalTime.of(9, 30, 15, 2_000), cats.get("first", LocalTime.class));
        assertEquals(LocalTime.of(12, 30, 15, 5_000), cats.get("last", LocalTime.class));

        var byTime = db.query.aggregate(new AggregateSpec<Table<Record>>()
                .groupBy("fed", "fed")
                .measure("pets", Measure.count())
                .orderBy("fed"));
        assertEquals(LocalTime.of(8, 30, 15, 1_000), byTime.get(0)
                .get("fed", LocalTime.class));

        var values = db.query.distinctValues("fed", PetDatabase.species("cat"), DistinctValues.Options.limit(10));
        assertEquals(List.of(LocalTime.of(9, 30, 15, 2_000), LocalTime.of(12, 30, 15, 5_000)), values.values()
                .stream()
                .map(DistinctValues.Value::value)
                .toList());
    }

    // :: What a statement writes

    /** A pet written through the guard and the generated columns' types, as every repository writes. */
    private void writePet(long id, LocalDate born, LocalDateTime seen, LocalTime fed) {
        DSL.using(db.dsl.configuration()
                .derive(new DataGuardListener()))
                .insertInto(DSL.table(unquotedName("pet")))
                .columns(DSL.field(unquotedName("id"), SQLDataType.BIGINT),
                        DSL.field(unquotedName("born"), Zoneless.DAY),
                        DSL.field(unquotedName("seen"), Zoneless.WALL_CLOCK),
                        DSL.field(unquotedName("fed"), SQLDataType.LOCALTIME(6)))
                .values(id, born, seen, fed)
                .execute();
    }

    private Pet pet(long id) {
        return db.query.fetchToList(null, (t, q, ctx) -> q.where(col(t, "id", Long.class).eq(id)))
                .get(0);
    }

    @Test
    public void aMomentAndATime_areCutAtTheMicrosecond_neverRoundedUp() {
        writePet(7, null, LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_999), LocalTime.MAX);
        var pet = pet(7);
        assertEquals(LocalDateTime.of(9999, 12, 31, 23, 59, 59, 999_999_000), pet.seen());
        assertEquals(LocalTime.of(23, 59, 59, 999_999_000), pet.fed());
    }

    @Test
    public void aMomentAndATimeWritten_areCutAtTheirColumnsDigits_neverRoundedIntoTheNextDay() {
        // the types a generated TIMESTAMP(0) and TIME(3) column has
        var at = DSL.field(unquotedName("at"), SQLDataType.LOCALDATETIME(0)
                .asConvertedDataType(new Zoneless.WallClockBinding()));
        var closes = DSL.field(unquotedName("closes"), SQLDataType.LOCALTIME(3));
        var id = DSL.field(unquotedName("id"), SQLDataType.BIGINT);
        var visit = DSL.table(unquotedName("visit_at"));
        var guarded = DSL.using(db.dsl.configuration()
                .derive(new DataGuardListener()));
        guarded.dropTableIfExists(visit)
                .execute();
        guarded.createTable(visit)
                .column(id)
                .column(at)
                .column(closes)
                .execute();
        try {
            var lastSecond = LocalDateTime.of(2026, 12, 30, 23, 59, 59, 700_000_000);
            guarded.insertInto(visit)
                    .set(id, 1L)
                    .set(at, DataGuardListener.cut(lastSecond, at))
                    .set(closes, DataGuardListener.cut(LocalTime.MAX, closes))
                    .execute();
            var row = guarded.select(at, closes)
                    .from(visit)
                    .where(id.eq(1L))
                    .fetchOne();
            assertEquals("the same day, at its last second", LocalDateTime.of(2026, 12, 30, 23, 59, 59), row.value1());
            assertEquals(LocalTime.of(23, 59, 59, 999_000_000), row.value2());
        } finally {
            guarded.dropTable(visit)
                    .execute();
        }
    }

    @Test
    public void aComparison_isMadeWithTheWholeValue_notCutAtTheColumnsDigits() {
        var at = DSL.field(unquotedName("at"), SQLDataType.LOCALDATETIME(0)
                .asConvertedDataType(new Zoneless.WallClockBinding()));
        var id = DSL.field(unquotedName("id"), SQLDataType.BIGINT);
        var visit = DSL.table(unquotedName("visit_cmp"));
        var guarded = DSL.using(db.dsl.configuration()
                .derive(new DataGuardListener()));
        guarded.dropTableIfExists(visit)
                .execute();
        guarded.createTable(visit)
                .column(id)
                .column(at)
                .execute();
        try {
            var ten = LocalDateTime.of(2026, 12, 30, 10, 0, 0);
            guarded.insertInto(visit)
                    .columns(id, at)
                    .values(1L, ten)
                    .values(2L, ten.plusSeconds(1))
                    .execute();
            var half = ten.plusNanos(500_000_000);
            assertEquals("10:00:00 is before 10:00:00.5", List.of(2L), ids(guarded, visit, id, at.ge(half)));
            assertEquals(List.of(1L), ids(guarded, visit, id, at.lt(half)));
            assertEquals(List.of(), ids(guarded, visit, id, at.eq(half)));
            assertEquals(List.of(1L, 2L), ids(guarded, visit, id, at.ne(half)));
            assertEquals(List.of(), ids(guarded, visit, id, at.in(half)));
        } finally {
            guarded.dropTable(visit)
                    .execute();
        }
    }

    private static List<Long> ids(DSLContext dsl, Table<?> table, Field<Long> id, Condition where) {
        return dsl.select(id)
                .from(table)
                .where(where)
                .orderBy(id)
                .fetch(id);
    }

    @Test
    public void aDayOrAMomentOutsideTheYears1To9999_isRefused() {
        assertThrows(InvalidRequestException.class, () -> writePet(8, null, LocalDateTime.of(10_000, 1, 1, 0, 0),
                null));
        assertThrows(InvalidRequestException.class, () -> writePet(8, LocalDate.of(0, 12, 31), null, null));
        writePet(8, LocalDate.of(1, 1, 1), LocalDateTime.of(9999, 12, 31, 23, 59), null);
        assertEquals(LocalDate.of(1, 1, 1), pet(8).born());
    }

    /** Run it with {@code -Duser.timezone=Europe/Berlin}: 02:30 of that day does not exist there. */
    @Test
    public void aWallClockTimeInADaylightSavingGap_isWrittenAsItIs() {
        var gap = LocalDateTime.of(2026, 3, 29, 2, 30);
        writePet(9, null, gap, null);
        assertEquals(gap, pet(9).seen());
        // a condition over a column made by hand, through Zoneless.of, and a value of its own, through Zoneless.value
        var found = db.query.fetchToList(null, (t, q, ctx) -> q.where(Zoneless.of(col(t, "seen", LocalDateTime.class))
                .eq(gap)));
        assertEquals(List.of(9L), found.stream()
                .map(Pet::id)
                .toList());
        var byValue = db.query.fetchToList(null, (t, q, ctx) -> q.where(col(t, "seen", LocalDateTime.class).eq(Zoneless
                .value(gap))));
        assertEquals(1, byValue.size());
    }

    @Test
    public void aWallClockTimeInlined_alwaysWritesItsSeconds() {
        var column = Zoneless.of(DSL.field(DSL.name("seen"), SQLDataType.LOCALDATETIME));
        var sql = DSL.using(org.jooq.SQLDialect.H2)
                .renderInlined(DSL.select(column)
                        .where(column.eq(LocalDateTime.of(2026, 3, 29, 10, 0))));
        assertTrue(sql, sql.contains("timestamp '2026-03-29 10:00:00'"));
    }

    @Test
    public void aColumnMadeByHand_keepsTheDigitsItDeclares() {
        assertEquals(0, Zoneless.of(DSL.field(DSL.name("at"), SQLDataType.LOCALDATETIME(0)))
                .getDataType()
                .precision());
        assertEquals(3, Zoneless.of(DSL.field(DSL.name("at"), SQLDataType.LOCALDATETIME(3)))
                .getDataType()
                .precision());
        assertEquals("none declared", 6, Zoneless.of(DSL.field(DSL.name("at"), LocalDateTime.class))
                .getDataType()
                .precision());
    }
}
