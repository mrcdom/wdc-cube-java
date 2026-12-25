package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import org.junit.Test;

/**
 * The maps of the presenters alive come from what the constructor was given: the first one there, then one at each
 * navigation's commit and at the release. No method of the subclass runs before the subclass is made.
 */
public class PresenterMapsTest {

    static final class CountingApp extends CubePlaceTest.TestApp {

        final List<Map<Integer, CubePresenter>> made;

        CountingApp(List<Map<Integer, CubePresenter>> made) {
            super(CubePlaceTest.Tree.ALL, () -> {
                var map = new TreeMap<Integer, CubePresenter>();
                made.add(map);
                return map;
            });
            this.made = made;
        }
    }

    @Test
    public void theFirstMap_theNavigationsAndTheReleases_comeFromTheSupplierGiven() {
        var made = new ArrayList<Map<Integer, CubePresenter>>();
        var app = new CountingApp(made);
        assertEquals("the first map is made by the constructor", 1, made.size());
        assertSame(made.get(0), app.presenterMap);

        assertTrue(app.flip(CubePlaceTest.Tree.A, app.newIntent()));
        assertSame("a navigation's commit makes the next one", made.get(made.size() - 1), app.presenterMap);
        assertTrue(app.presenterMap.containsKey(CubePlaceTest.Tree.A.getId()));

        app.release();
        assertSame("the release makes an empty one", made.get(made.size() - 1), app.presenterMap);
        assertTrue(app.presenterMap.isEmpty());
    }
}
