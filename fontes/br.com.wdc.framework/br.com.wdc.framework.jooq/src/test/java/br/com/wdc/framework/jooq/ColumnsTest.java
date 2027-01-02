package br.com.wdc.framework.jooq;

import static br.com.wdc.framework.jooq.Columns.keyOf;
import static br.com.wdc.framework.jooq.Columns.keysOf;
import static br.com.wdc.framework.jooq.Columns.orNull;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.time.DayOfWeek;
import java.util.Arrays;
import java.util.List;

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
    public void keysOf_givesTheKeysInOrder_orNullWhenThereIsNoList() {
        var partnerIds = keysOf(Unit::partners, Owner::id);

        assertEquals(List.of(7L, 3L), partnerIds.apply(new Unit()
                .withPartners(List.of(new Owner()
                        .withId(7L),
                        new Owner()
                                .withId(3L)))));
        assertEquals(List.of(), partnerIds.apply(new Unit()
                .withPartners(List.of())));
        assertEquals(Arrays.asList(null, null), partnerIds.apply(new Unit()
                .withPartners(Arrays.asList(new Owner(), null))));
        assertNull(partnerIds.apply(new Unit()));
    }

    @Test
    public void keysOf_takesAKeyOneRelationFurther() {
        var ownerIds = keysOf(Owner::units, keyOf(Unit::owner, Owner::id));

        assertEquals(Arrays.asList(7L, null), ownerIds.apply(new Owner()
                .withUnits(List.of(new Unit()
                        .withOwner(new Owner()
                                .withId(7L)),
                        new Unit()))));
    }

    @Test
    public void orNull_convertsAValue_andKeepsTheNull() {
        var code = orNull(DayOfWeek::name);

        assertEquals("MONDAY", code.apply(DayOfWeek.MONDAY));
        assertNull(code.apply(null));
    }
}
