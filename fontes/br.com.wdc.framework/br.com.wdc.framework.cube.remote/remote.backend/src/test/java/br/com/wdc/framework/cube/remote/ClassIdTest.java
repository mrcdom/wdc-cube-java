package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import br.com.wdc.framework.cube.Scope;
import br.com.wdc.framework.cube.remote.UnexpectedErrorAlertTest.FakeApp;

/**
 * A client draws a view by the component registered under its {@code CLASS_ID}: in a client's session, the host
 * refuses a second scope class with the id of another, the browser's included, instead of letting one screen be drawn
 * by another's component.
 */
public class ClassIdTest {

    public static class CardScope extends Scope {
        public static final String CLASS_ID = "class-id-test-card";
    }

    public static class CardCopyScope extends Scope {
        public static final String CLASS_ID = "class-id-test-card"; // copied and pasted
    }

    public static class FakeBrowserScope extends Scope {
        public static final String CLASS_ID = RemoteBrowserPresenter.BrowserScope.CLASS_ID;
    }

    @Test
    public void aScopeIsDrawnUnderItsOwnClassId() {
        var support = HostActionsOneAtATimeTest.supportOf(new FakeApp());
        assertEquals(CardScope.CLASS_ID, support.viewOf(new CardScope())
                .instanceId()
                .split(":")[0]);
        // another scope of the same class shares its id
        support.viewOf(new CardScope());
    }

    @Test
    public void aSecondScopeWithTheSameClassId_isRefused() {
        var support = HostActionsOneAtATimeTest.supportOf(new FakeApp());
        support.viewOf(new CardScope());
        var refused = assertThrows(IllegalStateException.class, () -> support.viewOf(new CardCopyScope()));
        assertTrue(refused.getMessage(), refused.getMessage()
                .contains(CardScope.class.getName()));
        // another client's session is another catalog
        HostActionsOneAtATimeTest.supportOf(new FakeApp())
                .viewOf(new CardCopyScope());
    }

    @Test
    public void aScopeWithTheBrowsersClassId_isRefused() {
        var support = HostActionsOneAtATimeTest.supportOf(new FakeApp());
        var refused = assertThrows(IllegalStateException.class, () -> support.viewOf(new FakeBrowserScope()));
        assertTrue(refused.getMessage(), refused.getMessage()
                .contains("BrowserScope"));
    }

}
