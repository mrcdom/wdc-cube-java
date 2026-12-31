package br.com.wdc.framework.jooq.parity;

import static br.com.wdc.framework.jooq.parity.PetDatabase.col;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.domain.criteria.Criteria;
import br.com.wdc.framework.domain.criteria.Criterion;
import br.com.wdc.framework.domain.criteria.TextCriterion;
import br.com.wdc.framework.domain.criteria.Words;
import br.com.wdc.framework.domain.exception.InvalidRequestException;
import br.com.wdc.framework.domain.repository.DistinctValues;
import br.com.wdc.framework.jooq.AggregateSpec;
import br.com.wdc.framework.jooq.CriterionTranslator;
import br.com.wdc.framework.jooq.Measure;
import br.com.wdc.framework.jooq.parity.PetDatabase.Ambient;
import br.com.wdc.framework.jooq.parity.PetDatabase.Pet;

/**
 * The persistence a repository relies on, on H2 (and on PostgreSQL with {@code WDC_TEST_PG_URL}): a slice and its
 * total, the ambient of a query, folded text and words, aggregates, a field's values and joins on demand.
 */
public class PersistenceParityTest {

    private PetDatabase db;

    @Before
    public void open() throws Exception {
        db = new PetDatabase();
    }

    @After
    public void close() throws Exception {
        db.close();
    }

    private static List<String> names(List<Pet> pets) {
        return pets.stream()
                .map(Pet::name)
                .toList();
    }

    private static final class PetCriteria implements Criteria {
        final TextCriterion<PetCriteria> name = new TextCriterion<>(this, "name");
        final TextCriterion<PetCriteria> city = new TextCriterion<>(this, "city");
        final TextCriterion<PetCriteria> species = new TextCriterion<>(this, "species");
        List<PetCriteria> groups = List.of();
        String note;

        PetCriteria() {
        }

        @Override
        public List<Criterion<?, ?>> criterions() {
            return List.of(name, city, species);
        }

        @Override
        public List<PetCriteria> anyOf() {
            return groups;
        }

        org.jooq.Condition apply(Table<Record> t) {
            return CriterionTranslator.and(List.of(
                    nonNull(CriterionTranslator.translate(col(t, "name", String.class), name)),
                    nonNull(CriterionTranslator.translate(col(t, "city", String.class), city)),
                    nonNull(CriterionTranslator.translate(col(t, "species", String.class), species))));
        }

        private static org.jooq.Condition nonNull(org.jooq.Condition c) {
            return c == null ? DSL.noCondition() : c;
        }
    }

    // :: C. A slice and its total

    @Test
    public void fetchAndCount_answersTheSliceAndTheTotal() {
        var counted = db.query.fetchAndCount(null, (t, ctx) -> DSL.noCondition(),
                (t, ctx) -> List.of(col(t, "id", Long.class).asc()), 2, 2);
        assertEquals(List.of("Farmácia São José", "Bubbles"), names(counted.items()));
        assertEquals(6, counted.totalItems());
    }

    @Test
    public void fetchAndCount_pastTheLastRow_stillCounts() {
        var counted = db.query.fetchAndCount(null, PetDatabase.species("dog"),
                (t, ctx) -> List.of(col(t, "id", Long.class).asc()), 10, 5);
        assertTrue(counted.items()
                .isEmpty());
        assertEquals(3, counted.totalItems());
    }

    @Test
    public void fetchAndCount_noneMatch_isZero() {
        var counted = db.query.fetchAndCount(null, PetDatabase.species("bird"), null, 0, 0);
        assertTrue(counted.items()
                .isEmpty());
        assertEquals(0, counted.totalItems());
    }

    // :: F. The ambient of a query

    @Test
    public void ambient_readsTheTranslatedColumn() {
        var pets = db.query.withAmbient(new Ambient("pt-BR"))
                .fetchToList(null, (t, q, ctx) -> q.orderBy(col(t, "id", Long.class).asc()));
        // an empty translation falls back to the default
        assertEquals(List.of("Rex", "Luvinhas", "Farmácia São José", "Bolhas", "Straße", "Thor"), names(pets));
        var english = db.query.withAmbient(new Ambient("en-US"))
                .fetchToList(null, (t, q, ctx) -> q.orderBy(col(t, "id", Long.class).asc()));
        assertEquals("Mittens", english.get(1)
                .name());
    }

    @Test
    public void ambient_reachesTheConditionsAndTheOrder() {
        var counted = db.query.withAmbient(new Ambient("pt-BR"))
                .fetchAndCount(null, (t, ctx) -> PetDatabase.translatedName(t, ctx)
                        .like("L%"), (t, ctx) -> List.of(PetDatabase.translatedName(t, ctx)
                                .asc()), 0, 0);
        assertEquals(List.of("Luvinhas"), names(counted.items()));
    }

    @Test
    public void ambient_readWithoutOne_isRefused() {
        var e = assertThrows(IllegalStateException.class, () -> db.query.fetchAndCount(null,
                (t, ctx) -> PetDatabase.translatedName(t, ctx)
                        .isNotNull(), null, 0, 0));
        assertTrue(e.getMessage(), e.getMessage()
                .contains("without one"));
    }

    // :: A. Folded text and words

    @Test
    public void words_foldAndSplit() {
        assertEquals("farmacia sao", Words.fold("Farmácia São"));
        assertEquals("strasse", Words.fold("Straße"));
        assertEquals(List.of("farmacia", "sao", "jose", "12a"), Words.split("Farmácia São-José 12A"));
        assertTrue(Words.matches("Farmácia São José", Words.split("farm sao")));
        assertFalse(Words.matches("Farmácia São José", Words.split("arm")));
    }

    private List<String> cities(PetCriteria criteria) {
        return db.query.fetchToList(null, (t, q, ctx) -> q.where(criteria.apply(t))
                .orderBy(col(t, "id", Long.class).asc()))
                .stream()
                .map(Pet::city)
                .toList();
    }

    @Test
    public void folded_matchesWithAccentsAndCaseAside() {
        var c = new PetCriteria();
        c.city.containingFolded("sao");
        assertEquals(List.of("São Paulo", "SÃO PAULO", "São José dos Campos"), cities(c));

        c = new PetCriteria();
        c.city.startingWithFolded("SÃO P");
        assertEquals(List.of("São Paulo", "SÃO PAULO"), cities(c));

        c = new PetCriteria();
        c.city.flike("%jose%");
        assertEquals(List.of("São José dos Campos"), cities(c));
    }

    @Test
    public void folded_keepsTheWildcardsOfTheValueLiteral() {
        var c = new PetCriteria();
        c.city.containingFolded("%");
        assertTrue(cities(c).isEmpty());
    }

    @Test
    public void matchingWords_eachWordStartsSomeWord() {
        var c = new PetCriteria();
        c.name.matchingWords("sao farm");
        assertEquals(List.of("Farmácia São José"),
                names(db.query.fetchToList(null, (t, q, ctx) -> q.where(c.apply(t)))));
        var none = new PetCriteria();
        none.name.matchingWords("arm");
        assertTrue(db.query.fetchToList(null, (t, q, ctx) -> q.where(none.apply(t)))
                .isEmpty());
        // a text with no word adds no request
        var empty = new PetCriteria();
        empty.name.matchingWords(" .. ");
        assertFalse(empty.name.isSet());
        // a text of words too long to be words asks something, and finds nothing
        var tooLong = new PetCriteria();
        tooLong.name.matchingWords("f".repeat(Words.MAX_WORD));
        assertTrue(tooLong.name.isSet());
        assertTrue(db.query.fetchToList(null, (t, q, ctx) -> q.where(tooLong.apply(t)))
                .isEmpty());
        // and is answered as no row, without the database's words function
        var condition = org.jooq.impl.DSL.using(org.jooq.SQLDialect.H2)
                .renderInlined(org.jooq.impl.DSL.selectOne()
                        .where(br.com.wdc.framework.jooq.CriterionTranslator.translate(
                                org.jooq.impl.DSL.field(org.jooq.impl.DSL.name("name"), String.class),
                                tooLong.name)));
        assertFalse(condition, condition.contains("wdc_words"));
    }

    // :: D. Aggregates

    @Test
    public void aggregate_groupsWithMeasuresInTheirOrder() {
        var rows = db.query.aggregate(new AggregateSpec<Table<Record>>()
                .groupBy("species", "species")
                .measure("pets", Measure.count())
                .measure("weight", Measure.sum("weight"))
                .measure("meanAge", Measure.<Table<Record>>avg("age")
                        .withScale(1))
                .measure("heaviest", Measure.max("weight"))
                .measure("cities", Measure.countDistinct("city"))
                .measure("adults", Measure.<Table<Record>>count()
                        .filtered((t, ctx) -> col(t, "age", Integer.class).ge(5)))
                .measure("oldest", Measure.first("name",
                        "id"))
                .orderBy("pets", true));
        assertEquals(3, rows.size());
        var dog = rows.get(0);
        assertEquals("dog", dog.get("species"));
        assertEquals(3L, dog.get("pets"));
        assertEquals(0, new BigDecimal("67.50").compareTo(dog.get("weight", BigDecimal.class)));
        assertEquals(0, new BigDecimal("6.5").compareTo(dog.get("meanAge", BigDecimal.class)));
        assertEquals(0, new BigDecimal("30.50").compareTo(dog.get("heaviest", BigDecimal.class)));
        assertEquals(3L, dog.get("cities"));
        assertEquals(2L, dog.get("adults"));
        assertEquals("Rex", dog.get("oldest"));
        // the order asked for, then the keys: cat (2) before fish (1)
        assertEquals("cat", rows.get(1)
                .get("species"));
        assertEquals("fish", rows.get(2)
                .get("species"));
    }

    @Test
    public void aggregate_withoutKeys_isOneRow_evenOverNoRow() {
        var rows = db.query.aggregate(new AggregateSpec<Table<Record>>()
                .measure("pets", Measure.count())
                .measure("weight", Measure.sum("weight"))
                .where(PetDatabase.species("bird")));
        assertEquals(1, rows.size());
        assertEquals(0L, rows.get(0)
                .get("pets"));
        assertNull(rows.get(0)
                .get("weight"));
    }

    @Test
    public void aggregate_overExpressions_withHavingAndLimit() {
        var rows = db.query.aggregate(new AggregateSpec<Table<Record>>()
                .groupBy("heavy", (t, ctx) -> DSL.when(col(t, "weight", BigDecimal.class).ge(new BigDecimal("10")),
                        DSL.inline("heavy"))
                        .otherwise(DSL.inline("light")))
                .measure("total", Measure.sumOf("age", "ownerId"))
                .measure("pets", Measure.count())
                .having(values -> DSL.field("{0}", Long.class, values.get("pets"))
                        .gt(1L))
                .orderBy("heavy")
                .limit(1));
        assertEquals(1, rows.size());
        assertEquals("heavy", rows.get(0)
                .get("heavy"));
        // ages 5 + 8 + (none), owners 1 + 2 + 1
        assertEquals(17L, rows.get(0)
                .get("total"));
    }

    @Test
    public void aggregate_per_isATopNWithinEachGroup() {
        var rows = db.query.aggregate(new AggregateSpec<Table<Record>>()
                .groupBy("species", "species")
                .groupBy("name", "name")
                .measure("weight", Measure.sum("weight"))
                .orderBy("species")
                .orderBy("weight", true)
                .limit(1)
                .per("species"));
        var top = new ArrayList<String>();
        rows.forEach(r -> top.add(r.get("species") + ":" + r.get("name")));
        assertEquals(List.of("cat:Straße", "dog:Rex", "fish:Bubbles"), top);
    }

    @Test
    public void aggregate_refusesWhatDoesNotHoldTogether() {
        assertThrows(InvalidRequestException.class, () -> db.query.aggregate(new AggregateSpec<Table<Record>>()
                .groupBy("x", "nope")));
        assertThrows(InvalidRequestException.class, () -> new AggregateSpec<Table<Record>>().groupBy("x", "name")
                .measure("x", Measure.count()));
        assertThrows(InvalidRequestException.class, () -> db.query.aggregate(new AggregateSpec<Table<Record>>()
                .measure("n", Measure.count())
                .orderBy("other")));
        assertThrows(InvalidRequestException.class, () -> db.query.aggregate(new AggregateSpec<Table<Record>>()
                .groupBy("s", "species")
                .measure("n", Measure.count())
                .per("s")));
        // the query's own names start with agg_, in any case, and a name twice in another case would be one column
        for (var own : List.of("agg_g", "AGG_N", "agg_r", "Agg_step", "agg_")) {
            var refused = assertThrows(InvalidRequestException.class, () -> new AggregateSpec<Table<Record>>()
                    .measure(own, Measure.count()));
            assertTrue(refused.getMessage(), refused.getMessage()
                    .contains("the query's own"));
        }
        new AggregateSpec<Table<Record>>().measure("aggregate", Measure.count());
        var inCase = assertThrows(InvalidRequestException.class, () -> new AggregateSpec<Table<Record>>()
                .groupBy("Species", "species")
                .measure("species", Measure.count()));
        assertTrue(inCase.getMessage(), inCase.getMessage()
                .contains("only in case"));
        var twice = assertThrows(InvalidRequestException.class, () -> new AggregateSpec<Table<Record>>()
                .groupBy("species", "species")
                .measure("species", Measure.count()));
        assertTrue(twice.getMessage(), twice.getMessage()
                .contains("declared twice"));
    }

    @Test
    public void aggregate_overAKeyWithParameters_leavesTheSharedSettingsAsTheyWere() {
        var before = db.dsl.settings()
                .getStatementType();
        var rows = db.query.aggregate(new AggregateSpec<Table<Record>>()
                .groupBy("heavy", (t, ctx) -> DSL.when(col(t, "weight", BigDecimal.class).ge(DSL.val(
                        new BigDecimal("10"))), DSL.val("heavy"))
                        .otherwise(DSL.val("light")))
                .measure("pets", Measure.count())
                .orderBy("heavy"));
        assertEquals(2, rows.size());
        assertEquals(before, db.dsl.settings()
                .getStatementType());
    }

    // :: B. A field's values

    @Test
    public void distinctValues_withTheirCounts_theBlankFirst() {
        var values = db.query.distinctValues("species", null, DistinctValues.Options.limit(10));
        assertEquals(List.of(new DistinctValues.Value("cat", 2, null), new DistinctValues.Value("dog", 3, null),
                new DistinctValues.Value("fish", 1, null)), values.values());
        assertFalse(values.more());

        var cities = db.query.distinctValues("city", PetDatabase.species("fish"), DistinctValues.Options.limit(10));
        assertEquals(List.of(new DistinctValues.Value(null, 1, null)), cities.values());
    }

    @Test
    public void distinctValues_byText_exactThenStartThenAnywhere() {
        var values = db.query.distinctValues("city", null, DistinctValues.Options.limit(10)
                .withText("sao paulo"));
        // both spellings fold the same, the exact text first
        assertEquals(List.of("SÃO PAULO", "São Paulo"), values.values()
                .stream()
                .map(v -> (String) v.value())
                .toList());
        var anywhere = db.query.distinctValues("city", null, DistinctValues.Options.limit(10)
                .withText("jose"));
        assertEquals(List.of("São José dos Campos"), anywhere.values()
                .stream()
                .map(v -> (String) v.value())
                .toList());
    }

    @Test
    public void distinctValues_sayWhenTheyAreCut() {
        var values = db.query.distinctValues("city", null, DistinctValues.Options.limit(2)
                .withBlank(false));
        assertEquals(2, values.values()
                .size());
        assertTrue(values.more());
    }

    @Test
    public void distinctValues_labelled_inTheOrderOfTheLabels() {
        var values = db.query.distinctValues("ownerId", PetDatabase.species("dog"), DistinctValues.Options.limit(10)
                .withBlank(false)
                .withLabel("ownerName"));
        assertEquals(List.of(new DistinctValues.Value(2L, 1, "Ana"), new DistinctValues.Value(1L, 2, "Zélia")),
                values.values());
    }

    @Test
    public void distinctValues_refuseWhatDoesNotHoldTogether() {
        assertThrows(InvalidRequestException.class, () -> db.query.distinctValues("nope", null,
                DistinctValues.Options.limit(1)));
        assertThrows(InvalidRequestException.class, () -> db.query.distinctValues("age", null,
                DistinctValues.Options.limit(1)
                        .withText("1")));
        assertThrows(InvalidRequestException.class, () -> db.query.distinctValues("city", null,
                DistinctValues.Options.limit(0)));
    }

    @Test
    public void criteriaWithout_leavesTheNamedFieldOut_andKeepsTheRest() {
        var criteria = new PetCriteria();
        criteria.species.eq("dog");
        criteria.city.containingFolded("sao");
        criteria.note = "kept";
        var group = new PetCriteria();
        group.name.eq("Rex");
        criteria.groups = List.of(group);

        var without = Criteria.without(criteria, "city");
        assertFalse(without.city.isSet());
        assertTrue(without.species.isSet());
        assertEquals("kept", without.note);
        assertEquals(criteria.groups, without.groups);
        // the criteria itself does not change
        assertTrue(criteria.city.isSet());
        assertThrows(IllegalArgumentException.class, () -> Criteria.without(criteria, "nope"));

        var values = db.query.distinctValues("city", (t, ctx) -> without.apply(t), DistinctValues.Options.limit(10));
        assertEquals(3, values.values()
                .size());
    }

    // :: E. A join on demand

    @Test
    public void join_readsTheOtherTableOnlyWhereAsked_once() {
        var sql = db.query.select(db.query.newProjectionBean(), (t, q, ctx) -> q.orderBy(
                col(ctx.join(t, PetDatabase.OWNER), "name", String.class).asc()
                        .nullsLast(), col(t, "id", Long.class).asc()))
                .getSQL();
        assertEquals(sql, 1, sql.split("(?i)left outer join")
                .length - 1);

        var pets = db.query.fetchToList(db.query.newProjectionBean(), (t, q, ctx) -> q.orderBy(
                col(ctx.join(t, PetDatabase.OWNER), "name", String.class).asc()
                        .nullsLast(), col(t, "id", Long.class).asc()));
        assertEquals(List.of("Mittens", "Farmácia São José", "Bubbles", "Rex", "Thor", "Straße"), names(pets));
        assertEquals("Zélia", pets.get(3)
                .ownerName());
        assertNull(pets.get(5)
                .ownerName());

        // the count asks for nothing of the owner: its select joins nothing
        var counted = db.query.fetchAndCount(null, PetDatabase.species("dog"), null, 0, 0);
        assertEquals(3, counted.totalItems());
    }

    @Test
    public void join_inAnAggregate() {
        var rows = db.query.aggregate(new AggregateSpec<Table<Record>>()
                .groupBy("owner", (t, ctx) -> col(ctx.join(t, PetDatabase.OWNER), "name", String.class))
                .measure("pets", Measure.count()));
        assertEquals("Ana", rows.get(0)
                .get("owner"));
        assertNull(rows.get(rows.size() - 1)
                .get("owner"));
    }

    @Test
    public void fold_onTheDatabase_isTheJavaRule() {
        var samples = List.of("Farmácia São José", "ÆØÅ æøå", "Straße ẞ", "Œuvre", "Łódź", "Þór", "İstanbul ıi",
                "ΣΊΣΥΦΟΣ", "Ǆemal", "ﬁne", "Ångström", "Crème Brûlée");
        for (var text : samples) {
            var folded = db.dsl.select(CriterionTranslator.folded(DSL.val(text)))
                    .fetchOne()
                    .value1();
            assertEquals(text, Words.fold(text), folded);
        }
        if (PetDatabase.onPostgres()) {
            // every code point of the BMP, in texts of a thousand, the same in SQL as in Java
            var text = new StringBuilder();
            for (int cp = 1; cp <= 0xFFFF; cp++) {
                if (cp >= Character.MIN_SURROGATE && cp <= Character.MAX_SURROGATE) {
                    continue;
                }
                text.appendCodePoint(cp)
                        .append(' ');
                if (text.length() > 2000 || cp == 0xFFFF) {
                    var chunk = text.toString();
                    var folded = db.dsl.select(CriterionTranslator.folded(DSL.val(chunk)))
                            .fetchOne()
                            .value1();
                    assertEquals("from U+" + Integer.toHexString(chunk.codePointAt(0)), Words.fold(chunk), folded);
                    text.setLength(0);
                }
            }
        }
        // the date column type reads as it is
        assertEquals(LocalDate.class, LocalDate.parse("2020-01-01")
                .getClass());
    }
}
