package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.commons.storage.ClientStorage;

/** An address's parameters come in the order of the path, root to deepest, whatever order the presenters' map keeps. */
public class AddressOrderTest {

    static final class App extends CubeApplication {

        final List<String> published = new ArrayList<>();

        App() {
            super(Tree.ALL);
        }

        @Override
        public void updateHistory() {
            this.published.add(this.newIntent()
                    .toString());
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

    /** Shows one parameter, which it writes back. */
    static class Shows extends AbstractCubePresenter<App, EmptyScope> {

        private final String name;
        private String value;

        Shows(App app, String name) {
            super(app, new EmptyScope());
            this.name = name;
        }

        @Override
        public boolean applyParameters(CubeIntent intent, boolean initialization, boolean deepest) {
            this.value = intent.getParameterAsString(this.name, null);
            return true;
        }

        @Override
        public void publishParameters(CubeIntent intent) {
            intent.setParameter(this.name, this.value);
        }
    }

    /**
     * A root, a section and a record whose ids fall in a hash map's buckets 15, 0 and 1: the map gives the section, the
     * record, then the root. The ids come from a counter every place takes from, so places that are only there to move
     * it come first.
     */
    static final class Tree {
        static final List<CubePlace> FILLERS = new ArrayList<>();
        static final CubePlace ROOT;
        static final CubePlace SECTION;
        static final CubePlace RECORD;
        static final List<CubePlace> ALL;

        static {
            var filler = CubePlace.root("filler", app -> null);
            while (filler.getId() % 16 != 14) {
                filler = CubePlace.root("filler", app -> null);
            }
            ROOT = CubePlace.root("root", (App app) -> new Shows(app, "ro-a"));
            SECTION = ROOT.child("section", (App app) -> new Shows(app, "se-b"));
            RECORD = SECTION.child("record", (App app) -> new Shows(app, "re-c"));
            ALL = List.of(ROOT, SECTION, RECORD);
        }
    }

    @Test
    public void theParameters_comeFromTheRootDown_whateverTheMapsOrder() {
        var app = new App();

        assertTrue(app.flip("record?re-c=3&se-b=2&ro-a=1"));

        var mapOrder = app.presenterMap.keySet()
                .stream()
                .toList();
        assertNotEquals("the map keeps another order than the path's",
                List.of(Tree.ROOT.getId(), Tree.SECTION.getId(), Tree.RECORD.getId()), mapOrder);
        assertEquals("record?ro-a=1&se-b=2&re-c=3", app.newIntent()
                .toString());
        assertEquals(List.of("record?ro-a=1&se-b=2&re-c=3"), app.published);
    }

    @Test
    public void aKeysClassBuiltWithoutAnIntent_startsFromThatAddress() {
        var app = new App();
        app.flip("record?ro-a=1&se-b=2&re-c=3");

        var keys = new CubeKeys<App>(app, null, Tree.RECORD) {
        };

        assertEquals("record?ro-a=1&se-b=2&re-c=3", keys.intent()
                .toString());
    }
}
