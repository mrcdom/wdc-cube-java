package br.com.wdc.store.test.presentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;

import br.com.wdc.framework.commons.storage.ClientStorage;
import br.com.wdc.framework.commons.storage.InMemoryClientStorage;
import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.presentation.ApiErrorMessages;
import br.com.wdc.store.presentation.StorageKeys;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.test.mock.StoreApplicationMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/**
 * An unexpected error is counted, so a view shows each one once as a toast; and a sign-in whose Home cannot open is
 * undone and said by the login, where it says a wrong password, as an unexpected error, not a connection problem.
 */
public class UnexpectedErrorTest extends BasePresentationTest {

    @Test
    public void theSameErrorTwice_isCountedTwice() {
        new LoginKeys(this.app).flip();
        var root = this.app.getRootView().scope;
        assertEquals(Integer.valueOf(0), root.errorSeq.get());

        this.app.alertUnexpectedError(null, "test", new IllegalStateException("same"));
        this.app.alertUnexpectedError(null, "test", new IllegalStateException("same"));

        assertEquals(Integer.valueOf(2), root.errorSeq.get());
        assertEquals(Messages.errorUnexpectedWithCause("same"), root.errorMessage.get());
    }

    /** An application whose session storage fails when the Home reads the kept cart: the Home cannot open. */
    static class HomeFailsApp extends StoreApplicationMock {

        private final InMemoryClientStorage failing = new InMemoryClientStorage() {
            @Override
            public String get(String key) {
                if (StorageKeys.CART.equals(key)) {
                    homeFails();
                }
                return super.get(key);
            }
        };

        /** What reading the kept cart does. */
        void homeFails() {
            throw new IllegalStateException("the session storage failed");
        }

        @Override
        public ClientStorage clientSessionStore() {
            return this.failing;
        }
    }

    @Test
    public void aSignInWhoseHomeFails_isUndone_andTheLoginSaysSo() {
        var failing = new HomeFailsApp();
        try {
            new LoginKeys(failing).flip();
            var root = failing.getRootView().scope;
            var loginView = LoginViewMock.cast(failing.viewOf(root.content.get()));
            loginView.scope.userName.set("jdoe");

            loginView.scope.onEnter.run("jdoe", "jdoe");

            assertNull("the sign-in is undone", failing.getSubject());
            assertNull(failing.clientPersistentStore()
                    .secure()
                    .get(StorageKeys.AUTH_TOKEN));
            assertEquals("the login stays", loginView.scope, root.content.get());
            assertEquals("an unexpected error, not a connection one", 8,
                    loginView.scope.error.code());
            assertEquals(Messages.errorUnexpectedWithCause("the session storage failed"),
                    loginView.scope.error.message());
            assertEquals("said by the login, not by a toast", Integer.valueOf(0), root.errorSeq.get());
        } finally {
            failing.release();
        }
    }

    @Test
    public void aSignInWhoseHomeFailsOnAnAction_saysTheActionsError_translated() {
        var failing = new HomeFailsApp() {
            @Override
            void homeFails() {
                throw new ApiException(Api.Error.UNAVAILABLE, "raw text from the server", (Throwable) null);
            }
        };
        try {
            new LoginKeys(failing).flip();
            var root = failing.getRootView().scope;
            var loginView = LoginViewMock.cast(failing.viewOf(root.content.get()));

            loginView.scope.onEnter.run("jdoe", "jdoe");

            assertNull(failing.getSubject());
            assertEquals(8, loginView.scope.error.code());
            assertEquals("by the error table, not the raw message", ApiErrorMessages.of(new ApiException(
                    Api.Error.UNAVAILABLE)), loginView.scope.error.message());
        } finally {
            failing.release();
        }
    }

    @Test
    public void theLoginStaysLoading_whileTheHomeOpens_andStopsOnceItFailed() {
        var seen = new java.util.ArrayList<Boolean>();
        var login = new LoginViewMock[1];
        var failing = new HomeFailsApp() {
            @Override
            void homeFails() {
                seen.add(login[0].scope.loading.get());
                super.homeFails();
            }
        };
        try {
            new LoginKeys(failing).flip();
            var root = failing.getRootView().scope;
            login[0] = LoginViewMock.cast(failing.viewOf(root.content.get()));

            login[0].scope.onEnter.run("jdoe", "jdoe");

            assertEquals("the fields stay disabled while the Home opens", java.util.List.of(true), seen);
            assertEquals("and not once the sign-in was undone", Boolean.FALSE, login[0].scope.loading.get());
        } finally {
            failing.release();
        }
    }

    @Test
    public void anUnexpectedErrorInANavigationThatFails_isStillShown() {
        var failing = new HomeFailsApp() {
            @Override
            void homeFails() {
                alertUnexpectedError(null, "while the Home opens", new IllegalStateException("told to the user"));
                super.homeFails();
            }
        };
        try {
            new LoginKeys(failing).flip();
            var root = failing.getRootView().scope;
            var loginView = LoginViewMock.cast(failing.viewOf(root.content.get()));

            loginView.scope.onEnter.run("jdoe", "jdoe");

            assertEquals("the Home did not open", loginView.scope, root.content.get());
            assertEquals("the toast stays", Integer.valueOf(1), root.errorSeq.get());
            assertEquals(Messages.errorUnexpectedWithCause("told to the user"), root.errorMessage.get());
        } finally {
            failing.release();
        }
    }

    @Test
    public void anUnexpectedErrorBeforeAnyNavigation_reachesTheRootScope_whichTheApplicationKeeps() {
        var fresh = new StoreApplicationMock();
        try {
            assertNull("no presenter yet", fresh.getRootPresenter());

            fresh.alertUnexpectedError(null, "before the first navigation", new IllegalStateException("early"));

            assertEquals(Integer.valueOf(1), fresh.getRootScope().errorSeq.get());
            assertEquals(Messages.errorUnexpectedWithCause("early"), fresh.getRootScope().errorMessage.get());

            new LoginKeys(fresh).flip();
            assertSame("the root presenter shows the scope the application keeps", fresh.getRootScope(),
                    fresh.getRootView().scope);
        } finally {
            fresh.release();
        }
    }
}
