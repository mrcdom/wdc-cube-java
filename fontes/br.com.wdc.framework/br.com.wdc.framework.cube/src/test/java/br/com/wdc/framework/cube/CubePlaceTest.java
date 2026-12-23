package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.Test;

import br.com.wdc.framework.commons.storage.ClientStorage;

public class CubePlaceTest {

    // ── Helper ─────────────────────────────────────────────────────────

    static class TestApp extends CubeApplication {

        final List<String> log = new ArrayList<>();

        TestApp() {
            this(Tree.ALL);
        }

        TestApp(List<CubePlace> places) {
            super(places);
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

        @Override
        protected Map<Integer, CubePresenter> createPresenterMap() {
            return new HashMap<>();
        }
    }

    static class LoggingPresenter extends AbstractCubePresenter<TestApp, EmptyScope> {

        private final String name;

        LoggingPresenter(TestApp app, String name) {
            super(app, new EmptyScope());
            this.name = name;
        }

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            app.log.add(name + (initialization ? "+" : "") + (deepest ? "!" : ""));
            return true;
        }

        @Override
        public void release() {
            app.log.add(name + "-");
        }
    }

    static final class Tree {
        static final CubePlace ROOT = CubePlace.root("root", (TestApp a) -> new LoggingPresenter(a, "root"));
        static final CubePlace A = ROOT.child("a", (TestApp a) -> new LoggingPresenter(a, "a"));
        static final CubePlace A1 = A.child("a1", (TestApp a) -> new LoggingPresenter(a, "a1"));
        static final CubePlace B = ROOT.child("b", (TestApp a) -> new LoggingPresenter(a, "b"));
        static final List<CubePlace> ALL = List.of(ROOT, A, A1, B);
    }

    // ── Tree ───────────────────────────────────────────────────────────

    @Test
    public void pathGoesFromTheRootDownToThePlace() {
        assertEquals(List.of(Tree.ROOT, Tree.A, Tree.A1), Tree.A1.getPath());
        assertSame(Tree.A, Tree.A1.getParent());
        assertEquals(List.of(Tree.A, Tree.B), Tree.ROOT.getChildren());
    }

    @Test
    public void aPlaceHasAGreaterIdThanItsAncestors() {
        assertTrue(Tree.A.getId() > Tree.ROOT.getId());
        assertTrue(Tree.B.getId() > Tree.ROOT.getId());
        assertTrue(Tree.A1.getId() > Tree.A.getId());
        assertNotEquals(Tree.A1.getId(), Tree.B.getId());
    }

    @Test
    public void theApplicationFindsItsPlacesByName() {
        var app = new TestApp();

        assertSame(Tree.A1, app.placeOf("a1"));
        assertSame(Tree.B, app.placeOf("b"));
        assertSame("an unknown name is the root", Tree.ROOT, app.placeOf("nope"));
        assertSame(Tree.ROOT, app.placeOf(null));
    }

    @Test
    public void theApplicationRefusesTwoPlacesWithOneName() {
        var root = CubePlace.root("r", (TestApp a) -> new LoggingPresenter(a, "r"));
        var x = root.child("x", (TestApp a) -> new LoggingPresenter(a, "x"));
        var alsoX = x.child("x", (TestApp a) -> new LoggingPresenter(a, "x"));

        assertThrows(IllegalArgumentException.class, () -> new TestApp(List.of(root, x, alsoX)));
    }

    @Test
    public void theApplicationHasOneRootAndOnlyOne() {
        var other = CubePlace.root("other", (TestApp a) -> new LoggingPresenter(a, "other"));

        assertThrows("two roots", IllegalArgumentException.class, () -> new TestApp(List.of(Tree.ROOT, other)));
        assertThrows("no root", IllegalArgumentException.class, () -> new TestApp(List.of(Tree.A, Tree.B)));
        assertThrows("a place of another tree", IllegalArgumentException.class,
                () -> new TestApp(List.of(Tree.ROOT, other.child("o", (TestApp a) -> new LoggingPresenter(a, "o")))));
    }

    @Test
    public void anApplicationWithNoPlacesHasNoRoot() {
        assertThrows(IllegalStateException.class, () -> new TestApp(List.of()).getRootPlace());
    }

    @Test
    public void aNavigationToAPlaceOfAnotherTreeIsRefused() {
        var other = CubePlace.root("elsewhere-root", (TestApp a) -> new LoggingPresenter(a, "x"));

        assertThrows(IllegalArgumentException.class, () -> new TestApp().flip(other, new CubeIntent()));
    }

    @Test
    public void theSameNameInAnotherTreeIsFine() {
        var other = CubePlace.root("other-tree", (TestApp a) -> new LoggingPresenter(a, "other"));
        var otherA = other.child("a", (TestApp a) -> new LoggingPresenter(a, "a"));

        assertSame(otherA, new TestApp(List.of(other, otherA)).placeOf("a"));
        assertSame(Tree.A, new TestApp().placeOf("a"));
    }

    // ── Navigation ─────────────────────────────────────────────────────

    @Test
    public void navigationWalksThePathAndReleasesWhatLeftIt() {
        var app = new TestApp();

        assertTrue(app.flip(Tree.A1, new CubeIntent()));
        assertEquals(List.of("root+", "a+", "a1+!"), app.log);
        assertSame(Tree.A1, app.getLastPlace());

        app.log.clear();
        assertTrue(app.flip(Tree.B, new CubeIntent()));
        assertEquals(List.of("root", "b+!", "a1-", "a-"), app.log);
    }

    /**
     * A presenter that sends the navigation elsewhere, on the session's first navigation: the presenters the interrupted
     * navigation made and the new one does not keep are released — none of them was current, which is no reason to
     * keep them.
     */
    @Test
    public void aRedirectOnTheFirstNavigation_releasesWhatTheInterruptedOneMade() {
        var root = CubePlace.root("redirects", (TestApp a) -> new LoggingPresenter(a, "root"));
        var elsewhere = root.child("elsewhere", (TestApp a) -> new LoggingPresenter(a, "elsewhere"));
        var guard = root.child("guard", (TestApp a) -> new LoggingPresenter(a, "guard") {
            @Override
            public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
                super.applyParameters(intent, initialization, deepest);
                app.flip(elsewhere, new CubeIntent());
                return false;
            }
        });
        var inside = guard.child("inside", (TestApp a) -> new LoggingPresenter(a, "inside"));
        var app = new TestApp(List.of(root, elsewhere, guard, inside));

        app.flip(inside, new CubeIntent());

        assertSame(elsewhere, app.getLastPlace());
        assertTrue("the guard the redirect left behind is released: " + app.log, app.log.contains("guard-"));
        assertFalse(app.log.contains("root-"));
    }

    /** A presenter that stops the composition (goAhead = false): it is where the screen is, and the current place. */
    @Test
    public void aCompositionThatStops_leavesTheCurrentPlaceWhereItStopped() {
        var root = CubePlace.root("stops", (TestApp a) -> new LoggingPresenter(a, "root"));
        var gate = root.child("gate", (TestApp a) -> new LoggingPresenter(a, "gate") {
            @Override
            public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
                super.applyParameters(intent, initialization, deepest);
                return false;
            }
        });
        var behind = gate.child("behind", (TestApp a) -> new LoggingPresenter(a, "behind"));
        var app = new TestApp(List.of(root, gate, behind));

        assertFalse(app.flip(behind, new CubeIntent()));

        assertEquals(List.of("root+", "gate+"), app.log);
        assertSame("the place of the last presenter that took it", gate, app.getLastPlace());
    }

    @Test
    public void goResolvesThePlaceByName() {
        var app = new TestApp();

        assertTrue(app.flip("a1?x=1"));
        assertSame(Tree.A1, app.getLastPlace());
        assertEquals("a1", app.newIntent().toString());
    }

    @Test
    public void goToAnUnknownNameGoesToTheRoot() {
        var app = new TestApp();

        assertTrue(app.flip("nope"));
        assertSame(Tree.ROOT, app.getLastPlace());
        assertFalse(app.getRootPlace().isUnresolved());
    }

    @Test
    public void anIntentNamingAPlaceOfAnotherTree_goesToThePlaceOfThisOneWithItsName() {
        var app = new TestApp();
        var otherRoot = CubePlace.root("other-root", (TestApp a) -> new LoggingPresenter(a, "x"));
        var otherA1 = otherRoot.child("a1", (TestApp a) -> new LoggingPresenter(a, "x"));
        var intent = new CubeIntent();
        intent.setPlace(otherA1);

        assertTrue(app.flip(intent));
        assertSame(Tree.A1, app.getLastPlace());
    }

    @Test
    public void aPlaceNameRefusesWhatAnAddressCannotCarryInAName() {
        for (var name : new String[] { "", " ", "a?b", "a&b", "a#b", "a=b", "a b" }) {
            assertThrows(name, IllegalArgumentException.class,
                    () -> Tree.ROOT.child(name, (TestApp a) -> new LoggingPresenter(a, "x")));
        }
    }

    @Test
    public void anAddress_keepsWhatFollowsTheFirstQuestionMark_inItsParameters() {
        var intent = CubeIntent.parse("a1?q=what?&n=1");

        assertEquals("a1", intent.getPlace()
                .getName());
        assertEquals("what?", intent.getParameterAsString("q", null));
        assertEquals("1", intent.getParameterAsString("n", null));
    }

    @Test
    public void anIntentWithNoPlace_readsAsUnknown_andAnAttributeIsRemoved() {
        var intent = new CubeIntent();
        intent.setAttribute("k", "v");

        assertEquals("unknown", intent.toString());
        assertEquals("v", intent.removeAttribute("k"));
        assertNull(intent.getAttribute("k"));
    }
}
