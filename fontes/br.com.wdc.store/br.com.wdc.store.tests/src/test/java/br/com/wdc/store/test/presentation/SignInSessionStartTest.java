package br.com.wdc.store.test.presentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

import org.junit.Test;

import br.com.wdc.framework.api.session.SessionStructs.SessionUser;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.test.mock.StoreApplicationMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/**
 * The credentials were right, but the session could not start (the application's hook failed): the sign-in is undone
 * as when the Home could not open, and the login says so.
 */
public class SignInSessionStartTest extends BasePresentationTest {

    @Test
    public void aSessionThatCannotStart_undoesTheSignIn() {
        this.app.release();
        this.app = new StoreApplicationMock(this.intercepts.overTheEnvironment()) {

            @Override
            protected void sessionStarted(SessionUser user) {
                throw new IllegalStateException("the subject could not be made");
            }
        };
        new LoginKeys(this.app).flip();
        var rootView = this.app.getRootView();
        var loginView = LoginViewMock.cast(this.app.viewOf(rootView.scope.content.get()));

        loginView.scope.onEnter.run("admin", "admin");

        assertNull("no one is signed in", this.app.user());
        assertEquals("the login stays", loginView.scope, rootView.scope.content.get());
        assertFalse("its fields are enabled again", loginView.scope.loading.get());
        assertNotNull("it says why", loginView.scope.error.get());
        assertFalse("the session ended on the server", this.app.getSession()
                .isOpen());
    }
}
