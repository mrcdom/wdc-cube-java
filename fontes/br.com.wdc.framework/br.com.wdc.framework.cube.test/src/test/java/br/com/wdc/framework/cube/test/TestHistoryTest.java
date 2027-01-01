package br.com.wdc.framework.cube.test;

import static org.junit.Assert.assertEquals;

import java.util.List;
import java.util.Set;

import org.junit.Test;

import br.com.wdc.framework.cube.HistoryReplace;
import br.com.wdc.framework.cube.test.TestHistory.Change;
import br.com.wdc.framework.cube.test.TestHistory.Step;

/** A publication that replaces entries up to a place: what it leaves in the history. */
public class TestHistoryTest {

    /** The places of a record and what opens over it. */
    private static final HistoryReplace UP_TO_RECORD = new HistoryReplace(null, Set.of("record", "page", "dialog"));

    private static TestHistory opened(String... addresses) {
        var history = new TestHistory();
        history.start(addresses[0]);
        for (var i = 1; i < addresses.length; i++) {
            history.publish(addresses[i], null);
        }
        history.clearChanges();
        return history;
    }

    @Test
    public void theAddressOfTheEntryBeforeTheRecord_goesBackToIt() {
        var history = opened("list", "record?id=7", "page?id=7", "dialog?id=7");

        history.publish("list", UP_TO_RECORD);

        assertEquals(0, history.currentIndex());
        assertEquals(List.of(new Change(Step.BACK, "list")), history.changes());
    }

    @Test
    public void anotherAddress_takesThePlaceOfTheEntryWhereTheRecordBegan() {
        var history = opened("list", "record?id=7", "dialog?id=7");

        history.publish("list?deleted=7", UP_TO_RECORD);

        assertEquals(1, history.currentIndex());
        assertEquals(List.of("list", "list?deleted=7", "dialog?id=7"), history.entries());
        assertEquals(List.of(new Change(Step.REPLACE, "list?deleted=7")), history.changes());
    }

    @Test
    public void theEntriesBeforeAnotherPlace_stay() {
        var history = opened("record?id=6", "list", "record?id=7", "dialog?id=7");

        history.publish("list", UP_TO_RECORD);

        assertEquals("the record opened before the list stays", 1, history.currentIndex());
        assertEquals("record?id=6", history.entries()
                .get(0));
    }

    /** As a browser, it knows only the trail of addresses before its entry: past them it goes no further back. */
    @Test
    public void moreEntriesUnderThePlaceThanTheTrail_landOnTheEarliestItKnows() {
        var addresses = new java.util.ArrayList<String>();
        addresses.add("list");
        for (int i = 0; i < TestHistory.TRAIL + 5; i++) {
            addresses.add("record?id=" + i);
        }
        var history = opened(addresses.toArray(String[]::new));
        var current = history.currentIndex();

        history.publish("list", UP_TO_RECORD);

        assertEquals("it lands where the trail begins", current - TestHistory.TRAIL, history.currentIndex());
        assertEquals(List.of(new Change(Step.REPLACE, "list")), history.changes());
    }

    @Test
    public void noEntryBeforeUnderThePlace_replacesTheCurrentOneAlone() {
        var history = opened("list", "dialog?id=7");

        history.publish("other", new HistoryReplace(null, Set.of("record")));

        assertEquals(List.of("list", "other"), history.entries());
        assertEquals(1, history.currentIndex());
    }
}
