package br.com.wdc.framework.jooq.parity;

import static br.com.wdc.framework.jooq.parity.PetDatabase.col;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.List;

import org.jooq.Record;
import org.jooq.Table;
import org.jooq.impl.DSL;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import br.com.wdc.framework.jooq.JsonQueryBuilder;
import br.com.wdc.framework.jooq.parity.PetDatabase.Owner;
import br.com.wdc.framework.jooq.parity.PetDatabase.Pet;

/**
 * A relation read through its key's shortcut (the projection asks only for the key) and through the subselect (it
 * asks for more) gives the same beans: none for a NULL key.
 */
public class RelationKeyTest {

    private PetDatabase db;

    @Before
    public void open() throws Exception {
        db = new PetDatabase();
    }

    @After
    public void close() throws Exception {
        db.close();
    }

    private List<Pet> fetch(Owner owner) {
        var prj = new Pet().withId(0L)
                .withOwner(owner);
        return db.query.fetchToList(prj, (t, q, ctx) -> q.orderBy(col(t, "id", Long.class).asc()));
    }

    /** The owner as read: its id, or "none" when there is no bean. */
    private static String read(Pet pet) {
        return pet.owner() == null ? "none" : String.valueOf(pet.owner()
                .id());
    }

    private static Long ownerId(Pet pet) {
        return pet.owner() == null ? null : pet.owner()
                .id();
    }

    @Test
    public void theKeysShortcut_readsANullKeyAsNoBean() {
        var pets = fetch(new Owner().withId(0L));
        // Straße has no owner
        assertNull(pets.get(4)
                .owner());
        assertEquals(Long.valueOf(1L), ownerId(pets.get(0)));
        assertNull(pets.get(0)
                .owner()
                .name());
    }

    @Test
    public void theShortcutAndTheSubselect_giveTheSameBeans() {
        var shortcut = fetch(new Owner().withId(0L));
        var subselect = fetch(new Owner().withId(0L)
                .withName("~"));
        assertEquals(List.of("1", "2", "2", "3", "none", "1"), subselect.stream()
                .map(RelationKeyTest::read)
                .toList());
        assertEquals(subselect.stream()
                .map(RelationKeyTest::read)
                .toList(), shortcut.stream()
                        .map(RelationKeyTest::read)
                        .toList());
        assertEquals("Zélia", subselect.get(0)
                .owner()
                .name());
    }

    @Test
    public void aKeyOfTwoColumns_isNoBeanOnlyWhenBothAreNull() {
        // the owner named by the pet's owner_id and its translated name: a key of two columns
        var pets = new JsonQueryBuilder<Pet, Table<Record>>()
                .setAlias("p")
                .setBeanFactory(Pet::new)
                .setTableFactory(PetDatabase::pet)
                .setDSLContextSupplier(() -> db.dsl)
                .addI64("id", p -> p.id(), (p, v) -> p.withId(v), t -> col(t, "id", Long.class))
                .addBeanField("owner", p -> p.owner(), (p, v) -> p.withOwner(v), db.ownerMapping(), cq -> cq.dsl()
                        .where(DSL.falseCondition()), key -> key.addI64("id", t -> col(t, "owner_id", Long.class))
                                .addStr("name", t -> col(t, "name_pt", String.class)))
                .build();
        db.dsl.execute("update pet set owner_id = null, name_pt = 'Trovão' where id = 6");

        var read = pets.fetchToList(new Pet().withId(0L)
                .withOwner(new Owner().withId(0L)
                        .withName("~")), (t, q, ctx) -> q.orderBy(col(t, "id", Long.class).asc()));
        // Farmácia São José: an owner, no translated name
        assertEquals(Long.valueOf(2L), read.get(2)
                .owner()
                .id());
        assertNull(read.get(2)
                .owner()
                .name());
        // Straße: neither
        assertNull(read.get(4)
                .owner());
        // Thor: no owner, a translated name
        assertNull(read.get(5)
                .owner()
                .id());
        assertEquals("Trovão", read.get(5)
                .owner()
                .name());
    }
}
