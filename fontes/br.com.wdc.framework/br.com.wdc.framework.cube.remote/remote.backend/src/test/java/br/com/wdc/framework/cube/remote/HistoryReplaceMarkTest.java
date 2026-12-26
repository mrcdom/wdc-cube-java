package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertFalse;

import org.junit.Test;

import br.com.wdc.framework.cube.CubeApplication;
import br.com.wdc.framework.cube.CubeIntent;
import br.com.wdc.framework.cube.remote.UnexpectedErrorAlertTest.FakeApp;

/**
 * The mark that an address replaces the history's current entry belongs to the publication it was set for: one whose
 * address cannot be read takes it all the same, and the next publication does not replace.
 */
public class HistoryReplaceMarkTest {

    static final class App extends FakeApp {

        RemoteApplicationSupport support;
        boolean unreadable;

        @Override
        public RemoteApplicationSupport getRemote() {
            return support;
        }

        @Override
        public CubeIntent newIntent() {
            if (this.unreadable) {
                throw new IllegalStateException("a presenter that cannot say its parameters");
            }
            return super.newIntent();
        }
    }

    @Test
    public void anAddressThatCannotBeRead_takesItsMark_withIt() {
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
            }

            @Override
            public boolean isAuthenticated() {
                return false;
            }
        }, RemoteAppSecurity.withKey(new byte[32]));
        app.support.postConstruct(app);

        app.replaceHistoryEntry();
        app.unreadable = true;
        app.support.updateHistory();

        assertFalse("the mark went with the publication that failed", app.takeHistoryReplace());
    }
}
