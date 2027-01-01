package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

/**
 * A child presenter takes care of a segment of its owner's screen with state of its own: it is made by the owner, lives
 * while the owner keeps it, is released with the owner (its own children first) or earlier, and goes with the undo of
 * a failed navigation that made it.
 */
public class ChildPresenterTest {

    static final class RootScope extends Scope {
        final Prop<Scope> content = prop("content");
    }

    static final class ScreenScope extends Scope {
        final Prop<Scope> tab = prop("tab");
    }

    static final class TabScope extends Scope {
        final Prop<String> text = prop("text", "");
    }

    /** The application of these places: holds the calls off the turn until the test runs them. */
    static final class App extends CubePlaceTest.TestApp {
        final List<Runnable> held = new ArrayList<>();
        final List<Throwable> failures = new ArrayList<>();
        final Dialogs<String> dialogs = new Dialogs<>(this, scope -> {
        });
        /** Set by a test: the screen lets the tab it leaves go, and changes the shown tab's field outside its props. */
        boolean closeTheTabLeft;
        boolean changeTheTabsField;

        App() {
            super(List.of(ROOT, SCREEN, OTHER));
        }

        @Override
        protected void startOffTurn(Runnable call) {
            held.add(call);
        }

        @Override
        public void alertUnexpectedError(br.com.wdc.framework.commons.log.Log logger, String message, Throwable error) {
            failures.add(error);
        }
    }

    static final class RootPresenter extends AbstractCubePresenter<App, RootScope> {

        RootPresenter(App app) {
            super(app, new RootScope());
        }

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            intent.setScopeSlot("content", this.scope.content::set);
            return true;
        }
    }

    /** Shows one tab of two, from the address: each tab a child made the first time it is shown. */
    static final class ScreenPresenter extends AbstractCubePresenter<App, ScreenScope> {

        TabPresenter a;
        TabPresenter b;
        boolean failAfterTheTab;

        ScreenPresenter(App app) {
            super(app, new ScreenScope());
        }

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            var shown = "b".equals(intent.getParameterAsString("tab", "a")) ? tab("b") : tab("a");
            var left = shown == this.a ? this.b : this.a;
            if (app.closeTheTabLeft && left != null && !left.isReleased()) {
                releaseChild(left);
                app.log.add((left.isReleased() ? "released" : "alive") + " during the navigation");
            }
            if (app.changeTheTabsField) {
                shown.changed++;
            }
            this.scope.tab.set(shown.scope);
            intent.getScopeSlot("content")
                    .setScope(this.scope);
            if (this.failAfterTheTab) {
                throw new IllegalStateException("the screen failed");
            }
            return true;
        }

        TabPresenter tab(String name) {
            if (name.equals("a")) {
                if (this.a == null || this.a.isReleased()) {
                    this.a = new TabPresenter(this, "a");
                }
                return this.a;
            }
            if (this.b == null || this.b.isReleased()) {
                this.b = new TabPresenter(this, "b");
            }
            return this.b;
        }

        void closeTab(TabPresenter tab) {
            releaseChild(tab);
        }

        @Override
        public void commitComputedState() {
            app.log.add("screen computes");
        }

        @Override
        public void release() {
            app.log.add("screen-");
        }
    }

    static final class TabPresenter extends ChildPresenter<App, ScreenPresenter, TabScope> {

        final String name;
        final List<String> loaded = new ArrayList<>();
        final Delivery<String> load = delivery(this.loaded::add);
        final Action touch = action(() -> this.scope.text.set("touched"));
        CounterPresenter counter;
        int changed;

        TabPresenter(ScreenPresenter owner, String name) {
            super(owner, new TabScope());
            this.name = name;
            this.counter = new CounterPresenter(this);
        }

        @Override
        public void commitComputedState() {
            app.log.add(this.name + " computes");
        }

        @Override
        public void release() {
            app.log.add(this.name + "-");
        }
    }

    /** A child of a child. */
    static final class CounterPresenter extends ChildPresenter<App, TabPresenter, EmptyScope> {

        CounterPresenter(TabPresenter owner) {
            super(owner, new EmptyScope());
        }

        @Override
        public void commitComputedState() {
            app.log.add(this.owner.name + ".counter computes");
        }

        @Override
        public void release() {
            app.log.add(this.owner.name + ".counter-");
        }
    }

    static final CubePlace ROOT = CubePlace.root("root", RootPresenter::new);
    static final CubePlace SCREEN = ROOT.child("screen", ScreenPresenter::new);
    static final CubePlace OTHER = ROOT.child("other", (App app) -> new RootPresenter(app));

    private static boolean go(App app, String tab) {
        var intent = app.newIntent();
        intent.setParameter("tab", tab);
        return app.flip(SCREEN, intent);
    }

    private static ScreenPresenter screen(App app) {
        return (ScreenPresenter) app.presenterMap.get(SCREEN.getId());
    }

    // :: Lifecycle

    @Test
    public void aChildIsReleasedWithItsOwner_itsOwnChildrenFirst_byANavigation() {
        var app = new App();
        assertTrue(go(app, "a"));
        var tab = screen(app).a;
        app.log.clear();

        assertTrue(app.flip(OTHER, app.newIntent()));

        assertEquals(List.of("a.counter-", "a-", "screen-"), app.log);
        assertTrue(tab.isReleased());
        assertTrue(tab.counter.isReleased());
    }

    @Test
    public void aChildIsReleasedWithItsOwner_lastMadeFirst_byTheApplicationsRelease() {
        var app = new App();
        assertTrue(go(app, "a"));
        assertTrue(go(app, "b"));
        app.log.clear();

        app.release();

        assertEquals(List.of("b.counter-", "b-", "a.counter-", "a-", "screen-"), app.log);
    }

    @Test
    public void theOwnerLetsAChildGo_atOnceOutsideANavigation() {
        var app = new App();
        assertTrue(go(app, "a"));
        var screen = screen(app);
        var tab = screen.a;
        app.log.clear();

        app.runAction(() -> screen.closeTab(tab));

        assertEquals(List.of("a.counter-", "a-"), app.log);
        assertTrue(tab.isReleased());
        assertEquals(List.of(), screen.children());
    }

    @Test
    public void theOwnerLetsAChildGo_onceTheNavigationIsAccepted_insideOne() {
        var app = new App();
        assertTrue(go(app, "a"));
        var a = screen(app).a;
        app.closeTheTabLeft = true;
        app.log.clear();

        assertTrue(go(app, "b"));

        assertEquals(List.of("alive during the navigation", "a.counter-", "a-"), app.log);
        assertTrue(a.isReleased());
        assertEquals(List.of(screen(app).b), screen(app).children());
    }

    @Test
    public void aChildLetGoInsideAFailedNavigation_staysAlive() {
        var app = new App();
        assertTrue(go(app, "a"));
        var screen = screen(app);
        var a = screen.a;
        app.closeTheTabLeft = true;
        screen.failAfterTheTab = true;

        assertThrows(IllegalStateException.class, () -> go(app, "b"));

        assertFalse(a.isReleased());
        assertEquals(List.of(a), screen.children());
    }

    @Test
    public void aReleasedOwner_takesNoChild() {
        var app = new App();
        assertTrue(go(app, "a"));
        var screen = screen(app);
        assertTrue(app.flip(OTHER, app.newIntent()));

        var refused = assertThrows(IllegalStateException.class, () -> new TabPresenter(screen, "late"));
        assertEquals("ScreenPresenter was released: it takes no child TabPresenter", refused.getMessage());
    }

    @Test
    public void aChildOfAnotherOwner_isNotLetGo() {
        var app = new App();
        assertTrue(go(app, "a"));
        var screen = screen(app);
        var other = new ScreenPresenter(app);

        assertThrows(IllegalArgumentException.class, () -> other.closeTab(screen.a));
        assertFalse(screen.a.isReleased());
    }

    // :: Guarding

    @Test
    public void aReleasedChild_runsNothingItBound_andGetsNoAnswer() {
        var app = new App();
        assertTrue(go(app, "a"));
        var tab = screen(app).a;
        app.runAction(() -> tab.load.start(() -> "late answer"));
        app.runAction(() -> screen(app).closeTab(tab));

        tab.touch.run();
        app.held.get(0)
                .run();

        assertEquals("", tab.scope.text.get());
        assertEquals(List.of(), tab.loaded);
    }

    @Test
    public void aLiveChild_runsItsActions_andGetsItsAnswers() {
        var app = new App();
        assertTrue(go(app, "a"));
        var tab = screen(app).a;
        app.runAction(() -> tab.load.start(() -> "answer"));

        tab.touch.run();
        app.held.get(0)
                .run();

        assertEquals("touched", tab.scope.text.get());
        assertEquals(List.of("answer"), tab.loaded);
    }

    @Test
    public void aReleasedChild_hasItsDialogsTakenAway() {
        var app = new App();
        assertTrue(go(app, "a"));
        var screen = screen(app);
        var tab = screen.a;
        var answers = new ArrayList<Boolean>();
        app.runAction(() -> app.dialogs.confirm(tab, "sure?", answers::add));
        assertEquals(1, app.dialogs.size());

        app.runAction(() -> screen.closeTab(tab));

        assertEquals(0, app.dialogs.size());
        assertNull(app.dialogs.current());
        assertEquals(List.of(), answers);
    }

    // :: A failed navigation

    @Test
    public void aFailedNavigation_releasesTheChildrenItMade_andKeepsTheOthers() {
        var app = new App();
        assertTrue(go(app, "a"));
        var screen = screen(app);
        var a = screen.a;
        screen.failAfterTheTab = true;
        app.log.clear();

        assertThrows(IllegalStateException.class, () -> go(app, "b"));

        assertEquals(List.of("b.counter-", "b-"), app.log);
        assertTrue(screen.b.isReleased());
        assertFalse(a.isReleased());
        assertEquals(List.of(a), screen.children());
        assertSame("the tab shown comes back", a.scope, screen.scope.tab.get());

        screen.failAfterTheTab = false;
        assertTrue(go(app, "b"));
        assertFalse("the owner makes it again", screen.b.isReleased());
        assertEquals(List.of(a, screen.b), screen.children());
    }

    @Test
    public void theUndoProbe_findsTheChildrenAsTheyWere() {
        var app = new App();
        var probe = UndoProbe.install(app);

        assertTrue(go(app, "a"));
        assertTrue(go(app, "b"));
        assertTrue(go(app, "a"));

        assertEquals(List.of(), probe.differences());
        assertEquals(List.of(screen(app).a, screen(app).b), screen(app).children());
        probe.assertUndoable();
    }

    @Test
    public void theUndoProbe_reportsAChildsOwnStateChangedOutsideItsProps() {
        var app = new App();
        var probe = UndoProbe.install(app);
        assertTrue(go(app, "a"));
        app.changeTheTabsField = true;

        assertTrue(go(app, "a"));

        assertEquals(1, probe.differences()
                .size());
        assertTrue(probe.differences()
                .get(0), probe.differences()
                        .get(0)
                        .contains("TabPresenter[0].changed"));
    }

    // :: Derived state

    @Test
    public void theChildrenCompute_beforeTheirOwner_eachWithItsOwnChildrenFirst() {
        var app = new App();
        assertTrue(go(app, "a"));
        assertTrue(go(app, "b"));
        app.log.clear();

        app.commitComputedState();

        var screenOnly = new ArrayList<>(app.log);
        screenOnly.removeIf(line -> line.startsWith("root"));
        assertEquals(List.of("a.counter computes", "a computes", "b.counter computes", "b computes", "screen computes"),
                screenOnly);
    }

}
