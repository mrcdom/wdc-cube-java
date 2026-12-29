package br.com.wdc.framework.domain.criteria;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.time.LocalDate;
import java.util.List;
import java.util.function.Consumer;

import org.junit.Test;

/** Every field of a fluent declaration is set by its {@code withXxx(condition)}, one condition per call. */
public class CriteriaWithTest {

    /** An application's criterion: it overrides {@code or()} and {@code and()}, so its own operators chain. */
    static final class TagCriterion<C> extends Criterion<C, String> {

        TagCriterion(C owner, String name) {
            super(owner, name);
        }

        @Override
        public TagCriterion<C> or() {
            super.or();
            return this;
        }

        @Override
        public TagCriterion<C> and() {
            super.and();
            return this;
        }

        C tagged(String tag) {
            return eq(tag.toLowerCase());
        }
    }

    static final class VisitCriteria implements Criteria {

        private final ComparableCriterion<VisitCriteria, LocalDate> day = new ComparableCriterion<>(this, "day");

        private final TextCriterion<VisitCriteria> note = new TextCriterion<>(this, "note");

        private final TagCriterion<VisitCriteria> tag = new TagCriterion<>(this, "tag");

        VisitCriteria withDay(Consumer<ComparableCriterion<VisitCriteria, LocalDate>> condition) {
            return Criteria.with(this, day, condition);
        }

        VisitCriteria withNote(Consumer<TextCriterion<VisitCriteria>> condition) {
            return Criteria.with(this, note, condition);
        }

        VisitCriteria withTag(Consumer<TagCriterion<VisitCriteria>> condition) {
            return Criteria.with(this, tag, condition);
        }

        @Override
        public List<Criterion<?, ?>> criterions() {
            return List.of(day, note, tag);
        }

        @Override
        public List<? extends Criteria> anyOf() {
            return List.of();
        }
    }

    @Test
    public void twoConditions_areTwoCalls_andAccumulate() {
        var start = LocalDate.of(2026, 12, 1);
        var end = LocalDate.of(2027, 1, 1);
        var criteria = new VisitCriteria()
                .withDay(day -> day.ge(start))
                .withDay(day -> day.lt(end));

        assertEquals("day all of [GE [2026-12-01], LT [2027-01-01]]", criteria.day.toString());
    }

    @Test
    public void aTestWithNoValue_isAMethodReference() {
        var criteria = new VisitCriteria()
                .withNote(Criterion::isNull);

        assertEquals("note all of [IS_NULL]", criteria.note.toString());
    }

    @Test
    public void or_keepsTheCriterionsType() {
        var criteria = new VisitCriteria()
                .withNote(note -> note.or().containing("cat"))
                .withNote(note -> note.containing("dog"))
                .withTag(tag -> tag.or().tagged("URGENT"));

        assertTrue(criteria.note.disjunctive());
        assertEquals(2, criteria.note.predicates().size());
        assertTrue(criteria.tag.disjunctive());
        assertEquals("urgent", criteria.tag.predicates().get(0).value());
    }

    @Test
    public void with_answersTheCriteria_andANullValueAddsNothing() {
        var criteria = new VisitCriteria();

        assertSame(criteria, criteria.withDay(day -> day.ge(null)));
        assertFalse(criteria.day.isSet());
    }
}
