package br.com.wdc.framework.cube;

import br.com.wdc.framework.commons.log.Log;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.Map;

import org.junit.Test;

public class GuardedActionTest {

    // ── Helper ─────────────────────────────────────────────────────────

    static class RecordingApp extends CubePlaceTest.TestApp {

        final List<Throwable> failures = new ArrayList<>();
        int historyUpdates;

        RecordingApp() {
            this(CubePlaceTest.Tree.ALL);
        }

        RecordingApp(List<CubePlace> places) {
            super(places);
        }

        @Override
        public void updateHistory() {
            historyUpdates++;
        }

        @Override
        public void alertUnexpectedError(Log logger, String message, Throwable error) {
            failures.add(error);
        }
    }

    static class ButtonsPresenter extends AbstractCubePresenter<RecordingApp, EmptyScope> {

        final List<String> calls = new ArrayList<>();

        final Action ok = action(() -> calls.add("ok"));
        final Action fails = action(() -> {
            throw new IllegalStateException("boom");
        });
        final ActionOf<Long> open = actionOf(id -> calls.add("open " + id));
        final ActionOf2<String, Integer> set = actionOf2((name, qty) -> calls.add(name + "=" + qty));

        ButtonsPresenter(RecordingApp app) {
            super(app, new EmptyScope());
        }
    }

    // ── Tests ──────────────────────────────────────────────────────────

    @Test
    public void runsTheBodyAndRepublishesTheAddress() {
        var app = new RecordingApp();
        var p = new ButtonsPresenter(app);

        p.ok.run();
        p.open.run(7L);
        p.set.run("qty", 3);

        assertEquals(List.of("ok", "open 7", "qty=3"), p.calls);
        assertEquals(3, app.historyUpdates);
        assertEquals(List.of(), app.failures);
    }

    @Test
    public void aFailureGoesToTheApplicationNotToTheCaller() {
        var app = new RecordingApp();
        var p = new ButtonsPresenter(app);

        p.fails.run();

        assertEquals(1, app.failures.size());
        assertSame(IllegalStateException.class, app.failures.get(0).getClass());
        assertEquals("The address is republished even after a failure", 1, app.historyUpdates);
    }

    // ── Event codes (remote clients) ───────────────────────────────────

    static class FormScope extends Scope {
        public static final String CLASS_ID = "abc123";

        public final Event onBuy = event(1);
        public final EventOf<Long> onRemove = eventOf(2, FormParam.asLong("p.id"));
        public final EventOf2<Long, Integer> onModify = eventOf2(3, FormParam.asLong("p.id"),
                FormParam.asInt("p.qty"));
        public final EventOf<String> onSecret = eventOf(4, FormParam.ciphered("p.secret"));
        public final EventOf3<Long, Integer, String> onNote = eventOf3(5, FormParam.asLong("p.id"),
                FormParam.asInt("p.qty"), FormParam.asString("p.note"));

        public final FieldProp<String> name = field(FormParam.asString("name"), null);
    }

    /** Deciphers by reversing the text: the store's remote host deciphers with the key of the connection. */
    static class CipherApp extends RecordingApp {
        @Override
        public String decipherClientValue(String b64Text) {
            return new StringBuilder(b64Text).reverse().toString();
        }
    }

    static class RemotePresenter extends AbstractCubePresenter<RecordingApp, FormScope> {

        final List<String> calls = new ArrayList<>();

        RemotePresenter(RecordingApp app) {
            super(app, new FormScope());
            scope.onBuy.bind(() -> calls.add("buy"));
            scope.onRemove.bind(id -> calls.add("remove " + id));
            scope.onModify.bind((id, qty) -> calls.add("modify " + id + "=" + qty));
            scope.onSecret.bind(v -> calls.add("secret " + v));
            scope.onNote.bind((id, qty, note) -> calls.add("note " + id + "=" + qty + " " + note));
        }

    }

    @Test
    public void theScopeDispatchesEachEventToTheActionDeclaredWithItsCode() throws Exception {
        var app = new CipherApp();
        var p = new RemotePresenter(app);
        var scope = p.scope;

        scope.dispatch(1, Map.of());
        scope.dispatch(2, Map.of("p.id", "7"));
        scope.dispatch(3, Map.of("p.id", 7.0, "p.qty", "2"));
        scope.dispatch(4, Map.of("p.secret", "cba"));
        scope.dispatch(5, Map.of("p.id", "7", "p.qty", 3.0, "p.note", "gift"));
        scope.sync(Map.of("name", "admin"));

        assertEquals(List.of("buy", "remove 7", "modify 7=2", "secret abc", "note 7=3 gift"), p.calls);
        assertEquals("admin", scope.name.get());
        assertEquals("Fired by code, the actions are still guarded", 6, app.historyUpdates);
    }

    @Test
    public void theViewRunsADeclaredEventAsAnyAction_withNoDecoding() {
        var p = new RemotePresenter(new CipherApp());

        p.scope.onSecret.run("plain");
        p.scope.onModify.run(1L, 3);

        assertEquals(List.of("secret plain", "modify 1=3"), p.calls);
    }

    @Test
    public void aCodeTheScopeDoesNotDeclare_isTheClientsMistake() {
        var p = new RemotePresenter(new RecordingApp());
        var failure = assertThrows(ClientInputException.class, () -> p.scope.dispatch(99, Map.of()));
        assertEquals("FormScope: event code 99 is not declared", failure.getMessage());
    }

    @Test
    public void anEventNoPresenterBound_isTheClientsMistake_andDoesNothingWhenTheViewRunsIt() {
        var scope = new FormScope();
        scope.onRemove.run(1L);
        var failure = assertThrows(ClientInputException.class, () -> scope.dispatch(2, Map.of("p.id", 1)));
        assertEquals("FormScope: event code 2 is not bound", failure.getMessage());
    }

    @Test
    public void aCipheredValueTheClientDidNotSend_isTheClientsMistake() {
        var p = new RemotePresenter(new CipherApp());
        assertThrows(ClientInputException.class, () -> p.scope.dispatch(4, Map.of()));
        assertEquals(List.of(), p.calls);
    }

    @Test
    public void aValueThatDoesNotDecode_isTheClientsMistake() {
        var p = new RemotePresenter(new RecordingApp());
        assertThrows(ClientInputException.class, () -> p.scope.dispatch(2, Map.of("p.id", "seven")));
        assertEquals(List.of(), p.calls);
    }

    @Test
    public void anEventBoundTwice_failsWhenThePresenterIsBuilt() {
        class Twice extends AbstractCubePresenter<RecordingApp, FormScope> {
            Twice() {
                super(new RecordingApp(), new FormScope());
                scope.onBuy.bind(() -> { });
                scope.onBuy.bind(() -> { });
            }
        }
        var failure = assertThrows(IllegalStateException.class, Twice::new);
        assertEquals("FormScope: event code 1 is bound twice", failure.getMessage());
    }

    // ── The scope declares the contract ────────────────────────────────

    @Test
    public void theScopeDeclaresItsEvents_inTheOrderOfItsFields() {
        var declared = DeclaredEvents.of(FormScope.class);
        assertEquals(List.of(1, 2, 3, 4, 5), List.copyOf(declared.keySet()));
        assertEquals(List.of("p.id", "p.qty", "p.note"), declared.get(5).params());
        assertEquals(new DeclaredEvents.Declared("onModify", 3, List.of("p.id", "p.qty"), Set.of(), false),
                declared.get(3));
        assertEquals("the client ciphers the secret", Set.of("p.secret"), declared.get(4).ciphered());
    }

    static class MeasuringScope extends Scope {
        public final EventOf<Integer> onMeasured = silentEventOf(1, FormParam.asInt("p.capacity"));
        public final Event onClick = event(2);
    }

    @Test
    public void anEventTheViewFiresWithoutTheUser_isDeclaredSilent() {
        var declared = DeclaredEvents.of(MeasuringScope.class);
        assertTrue("what the view measured goes silent", declared.get(1).silent());
        assertFalse("a click is the user's", declared.get(2).silent());
        assertTrue(new MeasuringScope().onMeasured.isSilent());
    }

    static class TwoOnOneCode extends Scope {
        public final Event a = event(1);
        public final Event b = event(1);
    }

    static class NotFinal extends Scope {
        public Action a = event(1);
    }

    static class InNoField extends Scope {
        InNoField() {
            eventOf(1, FormParam.asLong("p.id"));
        }
    }

    @Test
    public void aDeclarationThatContradictsItself_isRefused() {
        var failure = assertThrows(IllegalStateException.class, TwoOnOneCode::new);
        assertEquals("TwoOnOneCode: event code 1 is declared twice", failure.getMessage());
        assertThrows(IllegalStateException.class, () -> DeclaredEvents.of(NotFinal.class));
        assertThrows(IllegalStateException.class, () -> DeclaredEvents.of(InNoField.class));
    }

    @Test
    public void unboundActionsDoNothing() {
        Action.NOOP.run();
        ActionOf.<Long>noop().run(1L);
        ActionOf2.<String, String>noop().run("a", "b");
    }

    static class PanelOwnerScope extends Scope {
        static final class Panel extends Scope {
            public final Event onPick = event(1);
        }

        public final Event onSave = event(1);
        public final Prop<Panel> panel = prop("panel", new Panel());
    }

    /** A presenter that handles its own failures, as a screen with a message area does. */
    static class HandlingPresenter extends AbstractCubePresenter<RecordingApp, PanelOwnerScope> {

        final List<String> handled = new ArrayList<>();

        HandlingPresenter(RecordingApp app) {
            super(app, new PanelOwnerScope());
            scope.onSave.bind(this::onSave);
            scope.panel.get().onPick.bind(this::onPick);
        }

        private void onSave() {
            throw new IllegalStateException("save failed");
        }

        private void onPick() {
            throw new IllegalStateException("pick failed");
        }

        @Override
        protected void onActionFailure(Exception caught) {
            handled.add(caught.getMessage());
            if (caught.getMessage().startsWith("pick")) {
                throw new IllegalStateException("the handler failed too");
            }
        }
    }

    @Test
    public void anEventThatFails_goesToThePresenterThatHoldsItsScope_aSegmentsToo_andTheAddressFollowsRegardless() {
        var app = new RecordingApp();
        var p = new HandlingPresenter(app);

        p.scope.onSave.run();
        assertThrows(IllegalStateException.class, () -> p.scope.panel.get().onPick.run());

        assertEquals(List.of("save failed", "pick failed"), p.handled);
        assertEquals("not the application's", List.of(), app.failures);
        assertEquals("republished after both, the failed handler too", 2, app.historyUpdates);
    }

    @Test
    public void anErrorHasACodeOtherThanZero() {
        assertThrows(IllegalArgumentException.class, () -> new ScopeError<>(0, "none"));
    }

    @Test
    public void aDialogsPropsAreTheFrameworks() {
        var alert = new AlertScope<String>();

        assertThrows(IllegalArgumentException.class, () -> alert.message.set("by hand"));
        assertThrows(IllegalArgumentException.class, () -> alert.message.setSilently("by hand"));
    }

    @Test
    public void aPropThatHoldsScopes_isNeverWrittenSilently() {
        var scope = new PanelOwnerScope();

        assertThrows(IllegalArgumentException.class, () -> scope.panel.setSilently(new PanelOwnerScope.Panel()));
        assertThrows(IllegalArgumentException.class, () -> scope.panel.setSilently(null));
    }

    /** A list of rows, declared with {@code scopes("rows")}. */
    public static final class RowsScope extends Scope {
        public final ScopesProp<PanelOwnerScope.Panel> rows = scopes("rows");
    }

    @Test
    public void aListOfScopes_isNeverWrittenSilently_evenEmpty_andTheFailureNamesIt() {
        var scope = new RowsScope();

        var failure = assertThrows(IllegalArgumentException.class, () -> scope.rows.setSilently(List.of()));
        assertEquals("RowsScope.rows holds scopes: change it with set, which the views follow", failure.getMessage());
    }

    // ── A released presenter ───────────────────────────────────────────

    @Test
    public void aReleasedPresentersEventsAreLetGo_theClientsSubmitIsRefused_andTheViewsRunDoesNothing() {
        var p = new RemotePresenter(new RecordingApp());
        var scope = p.scope;

        p.markReleased();

        assertEquals(false, p.scope.onBuy.isBound());
        var failure = assertThrows(ClientInputException.class, () -> scope.dispatch(1, Map.of()));
        assertEquals("FormScope: event code 1 is not bound", failure.getMessage());
        p.scope.onRemove.run(1L);
        assertEquals(List.of(), p.calls);
    }

    @Test
    public void aScopeAPresenterLetGo_isBoundByTheNextOne() {
        var app = new RecordingApp();
        var kept = new FormScope();
        class Holder extends AbstractCubePresenter<RecordingApp, FormScope> {
            final List<String> calls = new ArrayList<>();

            Holder(RecordingApp owner, FormScope shown) {
                super(owner, shown);
                this.scope.onBuy.bind(this::onBuy);
            }

            private void onBuy() {
                calls.add("buy");
            }
        }
        var first = new Holder(app, kept);
        first.markReleased();
        var second = new Holder(app, kept);

        kept.onBuy.run();

        assertEquals(List.of(), first.calls);
        assertEquals(List.of("buy"), second.calls);
    }

    @Test
    public void aSegmentsEventRunsNothingForAReleasedPresenter() {
        var app = new RecordingApp();
        var p = new HandlingPresenter(app);
        var panel = p.scope.panel.get();

        p.markReleased();
        app.runAction(() -> panel.onPick.run());

        assertEquals(List.of(), p.handled);
        assertEquals(List.of(), app.failures);
    }

    // ── Form values ────────────────────────────────────────────────────

    @Test
    public void aCipheredValueWithNoApplication_isTheServersFailure() {
        assertThrows(IllegalStateException.class,
                () -> FormParam.ciphered("p.secret").read(Map.of("p.secret", "x"), null));
    }

    @Test
    public void aDecoderThatFails_isTheClientsMistake() {
        var param = FormParam.<Integer> of("p.n", value -> Integer.parseInt(String.valueOf(value)));
        assertThrows(ClientInputException.class, () -> param.read(Map.of("p.n", "x"), new RecordingApp()));
    }

    @Test
    public void anActionTakenBeforeThePresenterWasReleased_andCalledAfter_runsNothing() {
        var app = new RecordingApp();
        var p = new ButtonsPresenter(app);
        Action kept = p.ok;

        p.markReleased();
        kept.run();

        assertEquals(List.of(), p.calls);
        assertEquals("nothing republishes the address for it", 0, app.historyUpdates);
    }
}
