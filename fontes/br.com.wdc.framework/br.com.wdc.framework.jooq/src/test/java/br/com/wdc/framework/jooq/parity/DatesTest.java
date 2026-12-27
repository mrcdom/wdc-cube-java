package br.com.wdc.framework.jooq.parity;

import static br.com.wdc.framework.jooq.parity.PetDatabase.col;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.domain.criteria.ComparableCriterion;
import br.com.wdc.framework.domain.criteria.Criteria;
import br.com.wdc.framework.domain.criteria.Criterion;
import br.com.wdc.framework.domain.repository.DistinctValues;
import br.com.wdc.framework.jooq.AggregateSpec;
import br.com.wdc.framework.jooq.CriterionTranslator;
import br.com.wdc.framework.jooq.Measure;
import br.com.wdc.framework.jooq.parity.PetDatabase.Pet;

/** A DATE read as {@link LocalDate} ({@code addDay}) and a TIMESTAMP as {@link LocalDateTime} ({@code addLdt}). */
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

        @Override
        public List<Criterion<?, ?>> criterions() {
            return List.of(born);
        }

        @Override
        public List<BornCriteria> anyOf() {
            return List.of();
        }

        org.jooq.Condition apply(Table<Record> t) {
            var c = CriterionTranslator.translate(col(t, "born", LocalDate.class), born);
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
}
