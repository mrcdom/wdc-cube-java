package br.com.wdc.framework.cube;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.Test;

import br.com.wdc.framework.cube.FailedNavigationTest.App;
import br.com.wdc.framework.cube.FailedNavigationTest.Places;

/** What the application does with the presenters alive when one of them fails: it goes on with the others. */
public class PresenterLifeTest {

    private static App appAtTheDetail() {
        var app = new App();
        assertTrue(app.flip(Places.DETAIL, app.newIntent()));
        app.log.clear();
        return app;
    }

    @Test
    public void theDerivedFields_areAskedOfEveryLivePresenter_evenWhenOneOfThemFails() {
        var app = appAtTheDetail();
        app.onCompute = name -> {
            if (name.equals("home")) {
                throw new IllegalStateException("home cannot compute");
            }
        };

        app.commitComputedState();

        assertEquals(Set.of("root computes", "home computes", "detail computes"), Set.copyOf(app.log));
    }

    @Test
    public void releasingTheApplication_releasesItsPresenters_leavesFirst_evenWhenOneOfThemFails() {
        var app = appAtTheDetail();
        app.onRelease = name -> {
            if (name.equals("detail")) {
                throw new IllegalStateException("detail cannot be released");
            }
        };

        app.release();

        assertEquals(List.of("detail-", "home-", "root-"), app.log);
        assertEquals(0, app.presenterMap.size());
    }
}
