package br.com.wdc.framework.cube.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.ZoneId;
import java.util.List;
import java.util.function.UnaryOperator;

import org.junit.Test;

import br.com.wdc.framework.commons.locale.ClientLocale;
import br.com.wdc.framework.commons.storage.InMemoryClientStorage;
import br.com.wdc.framework.cube.AbstractCubePresenter;
import br.com.wdc.framework.cube.ChosenFile;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.CubeKeys;
import br.com.wdc.framework.cube.CubePlace;
import br.com.wdc.framework.cube.Delivery;
import br.com.wdc.framework.cube.Dialogs;
import br.com.wdc.framework.cube.Prop;
import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.UndoProbe;
import br.com.wdc.framework.cube.test.TestHistory.Change;
import br.com.wdc.framework.cube.test.TestHistory.Step;

/** A notes application, outside the framework, tested with no mock application of its own. */
public class TestHostTest {

    static final class NotesScope extends Scope {
        public final Prop<String> shown = prop("shown");
        public final Prop<Scope> content = prop("content");
    }

    static final class NoteScope extends Scope {
        public final Prop<Long> id = prop("id");
        public final Prop<String> text = prop("text");
        public final Prop<String> error = prop("error");
        /** Anything, for what no client can be sent. */
        public final Prop<Object> extra = prop("extra");
    }

    static final class NotesPresenter extends AbstractCubePresenter<NotesApp, NotesScope> {
        NotesPresenter(NotesApp app) {
            super(app, new NotesScope());
        }
    }

    static final class NotePresenter extends AbstractCubePresenter<NotesApp, NoteScope> {

        private final Delivery<String> load = delivery(this::loaded);

        NotePresenter(NotesApp app) {
            super(app, new NoteScope());
        }

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            if (this.app.actsWhileArriving) {
                this.action(() -> this.scope.error.set(null))
                        .run();
            }
            var id = new NoteKeys(this.app, intent).noteId();
            this.scope.id.set(id);
            this.load.start(() -> "note " + id);
            if (this.app.actsWhileArriving) {
                this.action(() -> this.scope.error.set(null))
                        .run();
            }
            if (this.app.failsToArrive) {
                throw new IllegalStateException("the navigation failed");
            }
            if (id.equals(this.app.redirectsFrom)) {
                this.action(() -> new NoteKeys(this.app).withNoteId(id + 1)
                        .flip())
                        .run();
            }
            return super.applyParameters(intent, initialization, deepest);
        }

        @Override
        public void publishParameters(CubeIntent intent) {
            new NoteKeys(this.app, intent).withNoteId(this.scope.id.get());
        }

        private void loaded(String text) {
            this.scope.text.set(text);
        }

        void onKeepThePresenter() {
            this.action(() -> this.scope.extra.set(List.of(this)))
                    .run();
        }

        void onDelete() {
            this.app.dialogs.confirm(this, "Delete it?", this::deleteAnswered);
        }

        private void deleteAnswered(boolean yes) {
            if (yes) {
                new NotesKeys(this.app).flipReplacing();
            }
        }

        void onDeleteEveryNoteEntry() {
            this.app.dialogs.confirm(this, "Delete it?", this::deleteEveryNoteEntryAnswered);
        }

        private void deleteEveryNoteEntryAnswered(boolean yes) {
            if (yes) {
                new NotesKeys(this.app).flipReplacing(NOTE);
            }
        }

        void onReadFile(ChosenFile file) {
            var read = this.app.clientFile(file, 100);
            this.load.start(() -> new String(read.getThrows(), java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    static final CubePlace NOTES = CubePlace.root("notes", NotesPresenter::new);
    static final CubePlace NOTE = NOTES.child("note", NotePresenter::new);

    static final class NotesKeys extends CubeKeys<NotesApp> {
        NotesKeys(NotesApp app) {
            super(app, null, NOTES);
        }
    }

    static final class NoteKeys extends CubeKeys<NotesApp> {
        NoteKeys(NotesApp app) {
            super(app, null, NOTE);
        }

        NoteKeys(NotesApp app, CubeIntent intent) {
            super(app, intent, NOTE);
        }

        Long noteId() {
            return intent().getParameterAsLong("nt-id", null);
        }

        NoteKeys withNoteId(Long id) {
            intent().setParameter("nt-id", id);
            return this;
        }
    }

    static final class NotesApp extends CubeApplication {

        final TestHost host = new TestHost(this);
        final Dialogs<String> dialogs = new Dialogs<>(this, dialog -> {
        });

        /** The note runs actions of its own inside {@code applyParameters}. */
        boolean actsWhileArriving;
        boolean failsToArrive;

        /** The note that leads to the next one, in an action of its own inside {@code applyParameters}. */
        Long redirectsFrom;

        NotesApp() {
            super(List.of(NOTES, NOTE));
            this.useHost(this.host);
        }

        Object presenter(CubePlace place) {
            return this.presenterMap.get(place.getId());
        }

        NotePresenter note() {
            return (NotePresenter) this.presenterMap.get(NOTE.getId());
        }
    }

    private static String noteAddress(long id) {
        var app = new NotesApp();
        var intent = new CubeIntent();
        intent.setPlace(NOTE);
        new NoteKeys(app, intent).withNoteId(id);
        return intent.toString();
    }

    @Test
    public void startedAtAnAddress_theApplicationIsThere_andTheHistoryHasThatEntry() {
        var app = new NotesApp();

        assertTrue(app.host.startAt(noteAddress(3)));

        assertEquals("note 3", app.note().scope.text.get());
        assertEquals(List.of(noteAddress(3)), app.host.history()
                .entries());
        assertEquals("nothing was published but the start", List.of(), app.host.history()
                .changes());
    }

    @Test
    public void aScopeThatCouldNotGoToAClient_failsTheTestThatShowsIt_namingTheProp() {
        var app = new NotesApp();
        app.host.startAt(noteAddress(3));
        // shown by the root, as a screen's content
        ((NotesPresenter) app.presenter(NOTES)).scope.content.set(app.note().scope);

        var failure = assertThrows(AssertionError.class, app.note()::onKeepThePresenter);

        assertEquals("A remote client could not be shown this screen: NoteScope.extra cannot be written: it holds a "
                + "NotePresenter, which is no data", failure.getMessage());
    }

    @Test
    public void theClientsStorages_mayBeHandedToTheHost() {
        var app = new NotesApp();
        var session = new InMemoryClientStorage();
        var persistent = new InMemoryClientStorage();

        var host = new TestHost(app, UnaryOperator.identity(), session, persistent);

        assertSame(session, host.sessionStore());
        assertSame(persistent, host.persistentStore());
    }

    @Test
    public void eachNavigation_isAnEntry_andBackGoesToTheOneBefore() {
        var app = new NotesApp();
        app.host.startAt("notes");

        new NoteKeys(app).withNoteId(1L)
                .flip();
        new NoteKeys(app).withNoteId(2L)
                .flip();
        assertTrue(app.host.back());

        assertEquals("note 1", app.note().scope.text.get());
        assertEquals(noteAddress(1), app.host.history()
                .current());
        assertEquals(List.of(new Change(Step.PUSH, noteAddress(1)), new Change(Step.PUSH, noteAddress(2)),
                new Change(Step.BACK, noteAddress(1))), app.host.history()
                        .changes());
    }

    @Test
    public void aNavigationThatReplaces_toTheEntryBefore_goesBackToIt() {
        var app = new NotesApp();
        app.host.startAt("notes");
        new NoteKeys(app).withNoteId(1L)
                .flip();

        app.note().onDelete();
        TestDialogs.answer(app.dialogs, true);

        assertEquals("notes", app.host.history()
                .current());
        assertEquals(List.of("notes", noteAddress(1)), app.host.history()
                .entries());
        assertEquals(new Change(Step.BACK, "notes"), app.host.history()
                .changes()
                .get(1));
    }

    @Test
    public void aNavigationThatReplacesUpToAPlace_takesThePlaceOfItsEntries_andGoesBackToTheEntryBeforeThem() {
        var app = new NotesApp();
        app.host.startAt("notes");
        new NoteKeys(app).withNoteId(1L)
                .flip();
        new NoteKeys(app).withNoteId(2L)
                .flip();

        app.note().onDeleteEveryNoteEntry();
        TestDialogs.answer(app.dialogs, true);

        assertEquals("notes", app.host.history()
                .current());
        assertEquals(0, app.host.history()
                .currentIndex());
        assertEquals(List.of("notes", noteAddress(1), noteAddress(2)), app.host.history()
                .entries());
    }

    @Test
    public void theHistoryUnderAnUndoProbe_isTheSameAsWithoutIt() {
        assertEquals(travel(new NotesApp()), travel(probed(new NotesApp())));
    }

    @Test
    public void anActionInsideANavigation_publishesNothing_theNavigationDoes() {
        var app = new NotesApp();
        app.actsWhileArriving = true;
        app.host.startAt(noteAddress(1));
        new NoteKeys(app).withNoteId(2L)
                .flip();
        new NoteKeys(app).withNoteId(3L)
                .flipReplacing();

        assertEquals(List.of(new Change(Step.PUSH, noteAddress(2)), new Change(Step.REPLACE, noteAddress(3))),
                app.host.history()
                        .changes());
    }

    @Test
    public void anActionInsideANavigationThatFails_leavesNothingInTheHistory() {
        var app = new NotesApp();
        app.host.startAt(noteAddress(1));
        app.actsWhileArriving = true;
        app.failsToArrive = true;

        assertThrows(IllegalStateException.class, () -> new NoteKeys(app).withNoteId(2L)
                .flip());

        assertEquals(List.of(noteAddress(1)), app.host.history()
                .entries());
        assertEquals(List.of(), app.host.history()
                .changes());
    }

    @Test
    public void theHistoryUnderAnUndoProbe_isTheSame_whenTheNavigationRunsAnAction() {
        var plain = new NotesApp();
        plain.actsWhileArriving = true;
        var probed = probed(new NotesApp());
        probed.actsWhileArriving = true;

        assertEquals(travel(plain), travel(probed));
    }

    @Test
    public void theHistoryUnderAnUndoProbe_isTheSame_whenAnActionInsideTheNavigationRedirectsIt() {
        var plain = new NotesApp();
        plain.redirectsFrom = 2L;
        var probed = probed(new NotesApp());
        probed.redirectsFrom = 2L;

        assertEquals(travel(plain), travel(probed));
    }

    private static NotesApp probed(NotesApp app) {
        UndoProbe.install(app);
        return app;
    }

    /** Opens notes, goes back, and deletes one from a dialog: what each publication did, then the entries. */
    private static List<Object> travel(NotesApp app) {
        app.host.startAt("notes");
        for (long id = 1; id <= 3; id++) {
            new NoteKeys(app).withNoteId(id)
                    .flip();
        }
        app.host.back();
        app.note().onDeleteEveryNoteEntry();
        TestDialogs.answer(app.dialogs, true);
        new NoteKeys(app).withNoteId(4L)
                .flip();
        app.note().onDelete();
        TestDialogs.answer(app.dialogs, true);
        new NoteKeys(app).withNoteId(5L)
                .flip();
        new NoteKeys(app).withNoteId(6L)
                .flipReplacing();
        return List.of(app.host.history()
                .changes(), app.host.history()
                        .entries(), app.host.history()
                                .currentIndex());
    }

    @Test
    public void aHeldAnswer_comesWhenTheTestReleasesIt() throws InterruptedException {
        var app = new NotesApp();
        app.host.startAt("notes");
        app.host.hold();

        new NoteKeys(app).withNoteId(7L)
                .flip();
        assertNull("the answer waits", app.note().scope.text.get());
        assertEquals(1, app.host.heldCount());

        app.host.runAllHeld();

        assertEquals("note 7", app.note().scope.text.get());
    }

    @Test
    public void aCallTheTestRanAlready_isNotRunAgain_byRunAllHeld() throws InterruptedException {
        var app = new NotesApp();
        app.host.startAt("notes");
        app.host.hold();
        var ran = new int[2];
        app.host.startOffTurn(() -> ran[0]++);
        app.host.startOffTurn(() -> ran[1]++);

        app.host.runHeldOffTurn(1);
        app.host.runAllHeld();

        assertEquals("the first ran once", 1, ran[0]);
        assertEquals("the second ran once", 1, ran[1]);
    }

    @Test
    public void aHeldCallThatFails_failsTheTest() {
        var app = new NotesApp();
        app.host.startAt("notes");
        app.host.hold();
        app.host.startOffTurn(() -> {
            throw new IllegalStateException("the call failed");
        });

        var thrown = assertThrows(IllegalStateException.class, () -> app.host.runAllHeld());
        assertEquals("the call failed", thrown.getMessage());
    }

    @Test
    public void theClocksZone_isTheClients() {
        var app = new NotesApp();
        app.host.startAt("notes");

        app.setClientLocale(new ClientLocale("ja-JP", "Asia/Tokyo"));

        assertEquals("the instant stays fixed", TestHost.NOW, app.clock()
                .instant());
        assertEquals(ZoneId.of("Asia/Tokyo"), app.clock()
                .getZone());
    }

    @Test
    public void aDialogNotOnScreen_isAFailureOfTheTest() {
        var app = new NotesApp();
        app.host.startAt("notes");

        assertThrows(AssertionError.class, () -> TestDialogs.closeAlert(app.dialogs));
    }

    @Test
    public void aFileKeptOnTheApplication_isRead_andTheClockAndLocaleAreFixed() {
        var app = new NotesApp();
        app.host.startAt(noteAddress(1));

        app.note().onReadFile(app.keepClientFile("a.txt", "text/plain", 5, () -> "hello".getBytes()));

        assertEquals("hello", app.note().scope.text.get());
        assertEquals(TestHost.NOW, app.clock()
                .instant());
        assertEquals("the client's zone", ZoneId.of("UTC"), app.clock()
                .getZone());
        assertEquals(TestHost.LOCALE, app.clientLocale());
    }
}
