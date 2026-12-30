package br.com.wdc.framework.jooq;

import static br.com.wdc.framework.jooq.Columns.keyOf;
import static br.com.wdc.framework.jooq.Columns.orNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.time.DayOfWeek;

import org.junit.Test;

import br.com.wdc.framework.jooq.ChangedColumnsTest.Owner;
import br.com.wdc.framework.jooq.ChangedColumnsTest.Unit;

public class ColumnsTest {

    @Test
    public void keyOf_givesTheRelatedKey_orNullWhenTheRelationIsNull() {
        var ownerId = keyOf(Unit::owner, Owner::id);

        assertEquals(Long.valueOf(7L), ownerId.apply(new Unit()
                .withOwner(new Owner()
                        .withId(7L))));
        assertNull(ownerId.apply(new Unit()));
        assertNull(ownerId.apply(new Unit()
                .withOwner(new Owner())));
    }

    @Test
    public void orNull_convertsAValue_andKeepsTheNull() {
        var code = orNull(DayOfWeek::name);

        assertEquals("MONDAY", code.apply(DayOfWeek.MONDAY));
        assertNull(code.apply(null));
    }
}
