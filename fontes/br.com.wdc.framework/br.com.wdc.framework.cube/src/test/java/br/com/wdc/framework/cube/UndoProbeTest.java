package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;

import org.junit.Test;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.commons.storage.ClientStorage;

/** The undo probe tries each navigation, undoes it, and reports what did not come back as it was. */
public class UndoProbeTest {

    static final class RootScope extends Scope {
        final Prop<Scope> content = prop("content");
    }

    /** A struct: plain fields, changed in place when a rule is broken. */
    static final class Holder {
        String text;

        Holder(String text) {
            this.text = text;
        }
    }

    static final class PageScope extends Scope {
        final Prop<String> shown = prop("shown", "");
        final Prop<Holder> holder = prop("holder", new Holder(""));
        final Prop<String> notice = keptProp("notice", null);
    }

    static final class App extends CubeApplication {

        App() {
            super(List.of(ROOT, PAGE));
        }

        /** The rules a page breaks, when set. */
        boolean privateField;
        boolean inPlace;
        boolean swapsCallback;
        boolean loads;
        boolean makesAChild;
        int navigations;

        /** What the page named does at the end of its {@code applyParameters}. */
        final Map<String, Consumer<PagePresenter>> onArrive = new HashMap<>();
        final List<String> alerts = new ArrayList<>();
        int published;

        @Override
        public void updateHistory() {
            this.published++;
        }

        @Override
        public void alertUnexpectedError(Log logger, String message, Throwable e) {
            this.alerts.add(message + ": " + e.getMessage());
        }

        @Override
        protected void startOffTurn(Runnable call) {
            call.run();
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

    static final class RootPresenter extends AbstractCubePresenter<App, RootScope> {

        RootPresenter(App app) {
            super(app, new RootScope());
        }

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            intent.setScopeSlot("slot", this.scope.content::set); // a method reference made again at each navigation
            return true;
        }
    }

    static final class PartPresenter extends ChildPresenter<App, PagePresenter, EmptyScope> {

        PartPresenter(PagePresenter owner) {
            super(owner, new EmptyScope());
        }
    }

    static final class PagePresenter extends AbstractCubePresenter<App, PageScope> {

        private ScopeSlot ownerSlot;
        private String lastShown = "";
        private final Delivery<String> load = delivery(text -> { });
        private final Prop<PartPresenter> part = state("part");
        /** What runs when the page is shown: another lambda of the same class for page b. */
        private Runnable onShow = this::showA;

        PagePresenter(App app) {
            super(app, new PageScope());
        }

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            app.navigations++;
            this.ownerSlot = intent.getScopeSlot("slot");
            var page = intent.getParameterAsString("p", "");
            this.scope.shown.set(page);
            this.scope.notice.set("about " + page);
            if (app.privateField) {
                this.lastShown = page;
            }
            if (app.swapsCallback) {
                this.onShow = page.equals("b") ? this::showB : this::showA;
            }
            if (app.inPlace) {
                this.scope.holder.get().text = page;
            }
            if (app.loads) {
                this.load.start(() -> page);
            }
            if (app.makesAChild) {
                this.part.set(new PartPresenter(this));
            }
            this.ownerSlot.setScope(this.scope);
            app.onArrive.getOrDefault(page, arrived -> { })
                    .accept(this);
            return true;
        }

        /** An action that leads to the page named. */
        void onGoTo(String page) {
            this.action(() -> go(this.app, page))
                    .run();
        }

        private void showA() {
            this.lastShown = "a";
        }

        private void showB() {
            this.lastShown = "b";
        }
    }

    static final CubePlace ROOT = CubePlace.root("probe-root", RootPresenter::new);
    static final CubePlace PAGE = ROOT.child("probe-page", PagePresenter::new);

    private static boolean go(App app, String page) {
        var intent = new CubeIntent();
        intent.setParameter("p", page);
        return app.flip(PAGE, intent);
    }

    private static PagePresenter page(App app) {
        return (PagePresenter) app.presenterMap.get(PAGE.getId());
    }

    @Test
    public void aPresenterThatKeepsItsStateInProps_isUndoneExactly_andTheNavigationStillRuns() {
        var app = new App();
        var probe = UndoProbe.install(app);

        assertTrue(go(app, "a"));
        assertTrue(go(app, "b"));

        assertEquals(List.of(), probe.differences());
        assertEquals(2, probe.navigationsProbed());
        assertEquals("tried, then run", 4, app.navigations);
        assertEquals("b", page(app).scope.shown.get());
        assertEquals("a kept prop is left as the trial set it, and is not a difference", "about b",
                page(app).scope.notice.get());
        probe.assertUndoable();
    }

    @Test
    public void aPrivateFieldChangedByAReusedPresenter_isReported() {
        var app = new App();
        app.privateField = true;
        var probe = UndoProbe.install(app);

        go(app, "a");
        go(app, "b");

        assertEquals(1, probe.differences()
                .size());
        var difference = probe.differences()
                .get(0);
        assertTrue(difference, difference.startsWith("to probe-page: PagePresenter(" + PAGE.getId() + ").lastShown: a -> b"));
        assertEquals("the real navigation set it too", "b", page(app).lastShown);
        assertThrows(AssertionError.class, probe::assertUndoable);
    }

    @Test
    public void aValueChangedInPlaceInsideAProp_isReported() {
        var app = new App();
        app.inPlace = true;
        var probe = UndoProbe.install(app);

        go(app, "a");
        go(app, "b");

        assertEquals(1, probe.differences()
                .size());
        var difference = probe.differences()
                .get(0);
        assertTrue(difference, difference.endsWith("holder.value.text: a -> b"));
    }

    @Test
    public void aLambdaReplacedByAnotherOfTheSameClass_isReported() {
        var app = new App();
        app.swapsCallback = true;
        var probe = UndoProbe.install(app);

        go(app, "a");
        go(app, "b");

        assertEquals(probe.differences()
                .toString(), 1, probe.differences()
                        .size());
        assertTrue(probe.differences()
                .get(0), probe.differences()
                        .get(0)
                        .contains(".onShow: lambda "));
        page(app).onShow.run();
        assertEquals("b", page(app).lastShown);
    }

    @Test
    public void aReusedPresenterThatLoads_orMakesItsFirstChild_showsNoDifference() {
        var app = new App();
        go(app, "a");
        var probe = UndoProbe.install(app);

        app.loads = true;
        go(app, "b");
        app.makesAChild = true;
        go(app, "c");

        assertEquals(List.of(), probe.differences());
        assertEquals("the real navigation made it", 1, page(app).children()
                .size());
    }

    @Test
    public void aRedirectMadeByAnActionInsideTheNavigation_isTried_withNoFailureToldAndNothingPublished() {
        var plain = new App();
        plain.onArrive.put("a", page -> page.onGoTo("redirected"));
        var probed = new App();
        probed.onArrive.putAll(plain.onArrive);
        UndoProbe.install(probed);

        go(plain, "a");
        go(probed, "a");

        assertEquals("redirected", page(probed).scope.shown.get());
        assertEquals(List.of(), probed.alerts);
        assertEquals(plain.published, probed.published);
    }

    @Test
    public void aNavigationAfterARedirectThatFailed_isPartOfTheTrialToo() {
        var app = new App();
        app.onArrive.put("a", page -> {
            try {
                go(app, "broken");
            } catch (IllegalStateException expected) {
                go(app, "b");
            }
        });
        app.onArrive.put("broken", page -> {
            throw new IllegalStateException("broken");
        });
        UndoProbe.install(app);
        var accepted = new ArrayList<String>();
        app.whenNavigationAccepted(() -> accepted.add(page(app).scope.shown.get()));

        go(app, "a");

        assertEquals("the trial accepted nothing", List.of("b"), accepted);
        assertEquals("the redirect that failed, as it was undone, and the navigation accepted", 2, app.published);
    }

    @Test
    public void anUninstalledProbe_triesNothing() {
        var app = new App();
        var probe = UndoProbe.install(app);
        probe.uninstall();

        go(app, "a");

        assertEquals(0, probe.navigationsProbed());
        assertEquals(1, app.navigations);
    }
}
