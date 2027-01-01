package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import org.junit.Test;

/** What a presenter keeps for itself: undone with a failed navigation, and no part of what its scope shows. */
public class PresenterStateTest {

    static final class HomeScope extends Scope {
        public final Prop<String> title = prop("title", "Home");
    }

    static final class RowScope extends Scope {
        public final Prop<String> text = prop("text");
    }

    static final class HomePresenter extends AbstractCubePresenter<App, HomeScope> {

        final Prop<Map<String, Object>> tabs = state("tabs", Map.of());
        final Prop<String> title = state("title");

        HomePresenter(App app) {
            super(app, new HomeScope());
        }

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            if (this.app.fails) {
                this.tabs.set(Map.of("pets", this));
                throw new IllegalStateException("the navigation fails");
            }
            return true;
        }
    }

    static final CubePlace HOME = CubePlace.root("home", HomePresenter::new);

    static final class App extends CubeApplication {

        boolean fails;

        App() {
            super(List.of(HOME));
        }

        HomePresenter home() {
            return (HomePresenter) this.presenterMap.get(HOME.getId());
        }
    }

    @Test
    public void aFailedNavigation_takesItBack() {
        var app = new App();
        app.flip("home");
        var home = app.home();
        home.tabs.set(Map.of("data", home));

        app.fails = true;
        assertThrows(IllegalStateException.class, () -> app.flip("home"));

        assertEquals(Map.of("data", home), home.tabs.get());
    }

    @Test
    public void itIsNoPropOfTheScope_evenWithTheNameOfOne_andItsChangeDrawsNothing() {
        var app = new App();
        app.flip("home");
        var home = app.home();
        var drawn = new AtomicInteger();
        home.scope.setUpdater(drawn::incrementAndGet);

        home.tabs.set(Map.of("data", home));
        home.title.set("mine");
        home.title.touch();

        assertEquals(0, drawn.get());
        assertEquals(List.of(home.scope.title), home.scope.props());
        assertEquals("Home", home.scope.title.get());
    }

    @Test
    public void aMessageNamesItByItsPresenter() {
        var app = new App();
        app.flip("home");
        var home = app.home();
        assertEquals("HomePresenter.tabs", home.scope.nameOf(home.tabs));
        assertEquals("HomeScope.title", home.scope.nameOf(home.scope.title));
        assertThrows(IllegalArgumentException.class, () -> home.state(" "));
    }

    @Test
    public void scopesItHolds_belongToTheApplication() {
        var app = new App();
        app.flip("home");
        var row = new RowScope();
        Prop<List<RowScope>> rows = app.home()
                .state("rows");

        rows.set(List.of(row));

        assertTrue(row.application() == app);
    }

    @Test
    public void theRootScope_isThereOnceANavigationIsAccepted() {
        var app = new App();
        assertEquals(null, app.rootScope());
        app.flip("home");
        assertEquals(app.home().scope, app.rootScope());
        app.release();
        assertFalse(app.rootScope() != null);
    }
}
