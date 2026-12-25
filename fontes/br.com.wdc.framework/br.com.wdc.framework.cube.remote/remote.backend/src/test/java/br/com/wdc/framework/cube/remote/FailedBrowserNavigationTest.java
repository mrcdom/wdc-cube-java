package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.Test;

import br.com.wdc.framework.commons.log.Log;
import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.remote.UnexpectedErrorAlertTest.FakeApp;

/**
 * A navigation the browser asks for that fails is the application's unexpected error, not only a line in the log: on
 * the page's start (which still draws what it has) and on a move of the browser's history.
 */
public class FailedBrowserNavigationTest {

    static final class App extends FakeApp {

        final List<String> alerts = new CopyOnWriteArrayList<>();
        RemoteApplicationSupport support;

        @Override
        public RemoteApplicationSupport getRemote() {
            return support;
        }

        @Override
        public void alertUnexpectedError(Log logger, String message, Throwable error) {
            alerts.add(message + ": " + error.getMessage());
        }
    }

    private static App appThatCannotGo() {
        var app = new App();
        app.support = new RemoteApplicationSupport("s", new RemoteApplicationSupport.Host() {
            @Override
            public CubeApplication getCubeApp() {
                return app;
            }

            @Override
            public RemoteApplicationRegistry<?> getRegistry() {
                return null;
            }

            @Override
            public void performGo(CubeIntent intent) {
                throw new IllegalStateException("no way there");
            }

            @Override
            public boolean isAuthenticated() {
                return false;
            }
        }, RemoteAppSecurity.withKey(new byte[32]));
        app.support.postConstruct(app);
        return app;
    }

    @Test
    public void aStartThatFails_isTheApplicationsUnexpectedError() {
        var app = appThatCannotGo();

        app.support.getBrowserPresenter()
                .scope()
                .dispatch(-1, Map.of("p.path", "home"));

        assertEquals(1, app.alerts.size());
        assertTrue(app.alerts.get(0), app.alerts.get(0)
                .startsWith("The page's start failed: "));
    }

    @Test
    public void aMoveOfTheHistoryThatFails_isTheApplicationsUnexpectedError() {
        var app = appThatCannotGo();

        app.support.getBrowserPresenter()
                .scope()
                .dispatch(-2, Map.of("p.path", "home"));

        assertEquals(1, app.alerts.size());
        assertTrue(app.alerts.get(0), app.alerts.get(0)
                .startsWith("During an action of RemoteBrowserPresenter: "));
    }
}
