package br.com.wdc.framework.domain.criteria;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

/** {@link Criteria#without} copies a criteria without some of its fields, keeping everything else. */
public class CriteriaWithoutTest {

    static final class PetCriteria implements Criteria {

        private final Criterion<PetCriteria, String> state = new Criterion<>(this, "state");

        private final TextCriterion<PetCriteria> name = new TextCriterion<>(this, "name");

        private int limit;

        PetCriteria withState(String value) {
            return state.eq(value);
        }

        PetCriteria withName(String value) {
            return name.like(value);
        }

        PetCriteria withLimit(int value) {
            this.limit = value;
            return this;
        }

        @Override
        public List<Criterion<?, ?>> criterions() {
            return List.of(state, name);
        }

        @Override
        public List<? extends Criteria> anyOf() {
            return List.of();
        }
    }

    static final class NoDefaultConstructor implements Criteria {

        private final Criterion<NoDefaultConstructor, String> state = new Criterion<>(this, "state");

        NoDefaultConstructor(String unused) {
            // only this one
        }

        @Override
        public List<Criterion<?, ?>> criterions() {
            return List.of(state);
        }

        @Override
        public List<? extends Criteria> anyOf() {
            return List.of();
        }
    }

    @Test
    public void theCopy_dropsTheNamedField_andKeepsTheOthersAndItsValues() {
        var criteria = new PetCriteria()
                .withState("SP")
                .withName("Rex%")
                .withLimit(7);

        var copy = Criteria.without(criteria, "state");

        assertNotSame(criteria, copy);
        assertFalse(copy.state.isSet());
        assertEquals(criteria.name.toString(), copy.name.toString());
        assertEquals(7, copy.limit);
        assertTrue("the source keeps its field", criteria.state.isSet());
    }

    @Test
    public void aClassCopiedAgain_givesTheSameResult() {
        var first = Criteria.without(new PetCriteria()
                .withState("SP")
                .withLimit(1), "name");
        var second = Criteria.without(new PetCriteria()
                .withState("RJ")
                .withLimit(2), "name");

        assertTrue(first.state.isSet());
        assertEquals(1, first.limit);
        assertEquals(2, second.limit);
        assertEquals(new PetCriteria()
                .withState("RJ").state.toString(), second.state.toString());
    }

    @Test
    public void anUnknownName_isRefused() {
        var failure = assertThrows(IllegalArgumentException.class,
                () -> Criteria.without(new PetCriteria(), "color"));
        assertEquals("PetCriteria has no field named color", failure.getMessage());
    }

    @Test
    public void aCriteriaWithNoConstructorWithoutArguments_isRefused() {
        var failure = assertThrows(IllegalArgumentException.class,
                () -> Criteria.without(new NoDefaultConstructor("x"), "state"));
        assertTrue(failure.getMessage(), failure.getMessage().contains("it needs a constructor without arguments"));
    }
}
