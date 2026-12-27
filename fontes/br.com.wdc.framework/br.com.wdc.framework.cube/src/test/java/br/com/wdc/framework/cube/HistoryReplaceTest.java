package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.Test;

import br.com.wdc.framework.commons.storage.ClientStorage;

/** What the application asks the next address to do to the history, and what a host reads of it. */
public class HistoryReplaceTest {

    static final class Plain extends AbstractCubePresenter<App, EmptyScope> {

        Plain(App app) {
            super(app, new EmptyScope());
        }
    }

    static final CubePlace ROOT = CubePlace.root("root", Plain::new);
    static final CubePlace LIST = ROOT.child("list", Plain::new);
    static final CubePlace RECORD = ROOT.child("record", Plain::new);
    static final CubePlace PAGE = RECORD.child("page", Plain::new);
    static final CubePlace DIALOG = PAGE.child("dialog", Plain::new);

    static final class App extends CubeApplication {

        App() {
            super(List.of(ROOT, LIST, RECORD, PAGE, DIALOG));
        }

        @Override
        public void updateHistory() {
            // NOOP
        }

        @Override
        public ClientStorage clientSessionStore() {
            return null;
        }

        @Override
        public ClientStorage clientPersistentStore() {
            return null;
        }
    }

    @Test
    public void upToAPlace_namesItAndThePlacesUnderIt_once() {
        var app = new App();

        app.replaceHistoryEntries(RECORD);

        var replace = app.takeHistoryReplacement();
        assertSame(RECORD, replace.upTo());
        assertEquals(Set.of("record", "page", "dialog"), replace.placesUnder());
        assertNull("taken once", app.takeHistoryReplacement());
    }

    @Test
    public void theCurrentEntryAlone_namesNoPlace_andTheBooleanReadsIt() {
        var app = new App();

        app.replaceHistoryEntry();
        assertSame(HistoryReplace.CURRENT, app.takeHistoryReplacement());

        app.replaceHistoryEntries(RECORD);
        assertTrue(app.takeHistoryReplace());
        assertFalse(app.takeHistoryReplace());
    }

    @Test
    public void aPlaceTheApplicationDoesNotList_isRefused() {
        var app = new App();
        var stranger = CubePlace.root("stranger", Plain::new);

        assertThrows(IllegalArgumentException.class, () -> app.replaceHistoryEntries(stranger));
    }

    @Test
    public void theEntriesBefore_underThePlace_areThoseAtTheEndOfTheTrail() {
        var replace = new HistoryReplace(RECORD, Set.of("record", "page", "dialog"));

        assertTrue(replace.covers("page?id=7&sign=x"));
        assertTrue(replace.covers("record"));
        assertFalse(replace.covers("list?id=7"));
        assertEquals(2, replace.entriesBefore(List.of("record?id=6", "list", "record?id=7", "page?id=7")));
        assertEquals(0, replace.entriesBefore(List.of("record?id=7", "list")));
        assertEquals(0, HistoryReplace.CURRENT.entriesBefore(List.of("record?id=7")));
    }
}
