package br.com.wdc.store.test.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;

import java.util.Map;

import org.junit.Test;

import br.com.wdc.framework.cube.ClientInputException;
import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.framework.auth.AuthenticationServiceImpl;
import br.com.wdc.store.presentation.StorageKeys;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.mock.viewimpl.HomeViewMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/**
 * The application keeps the whole cycle of the session: a sign-in starts it, the user's sign-out ends it with the saved
 * cart, and a session the server would not take is lost once, to the login, which says why, keeping the saved cart.
 */
public class SessionLifecycleTest extends BasePresentationTest {

    private HomeViewMock signIn() {
        new LoginKeys(this.app).flip();
        var root = this.app.getRootView();
        LoginViewMock.cast(this.app.viewOf(root.scope.content.get())).scope.onEnter.run("jdoe", "jdoe");
        return HomeViewMock.cast(this.app.viewOf(root.scope.content.get()));
    }

    private LoginViewMock login() {
        return LoginViewMock.cast(this.app.viewOf(this.app.getRootView().scope.content.get()));
    }

    private static AuthenticationServiceImpl auth() {
        return (AuthenticationServiceImpl) AuthenticationService.BEAN.get();
    }

    @Test
    public void aLostSession_takesTheUserToTheLogin_toldWhy_keepingTheSavedCart_andTheApplicationGoesOnWorking() {
        var home = signIn();
        var saved = DBReset.JOHN_DOE_ID + "|" + DBReset.WILSON_BALL_ID + ":2";
        this.app.clientSessionStore()
                .set(StorageKeys.CART, saved);
        // the user's sessions are ended (a new password, say): the next action is refused, and so is the renewal
        auth().endSessionsOf(DBReset.JOHN_DOE_ID);

        home.getProductsPanelScope().onOpenProduct.run(DBReset.COFFEE_MAKER_ID);

        assertEquals(Messages.errorSigninSessionEnded(), login().scope.error.message());
        assertNull(this.app.getSubject());
        assertNull(this.app.clientPersistentStore()
                .secure()
                .get(StorageKeys.AUTH_TOKEN));
        assertEquals("the saved cart stays", saved, this.app.clientSessionStore()
                .get(StorageKeys.CART));
        assertEquals("no unexpected-error alert", Integer.valueOf(0), this.app.getRootView().scope.errorSeq.get());

        signIn();
        assertNotNull("the user signs in again", this.app.getSubject());
    }

    @Test
    public void aSessionLostTwice_goesToTheLoginOnce() {
        signIn();
        auth().endSessionsOf(DBReset.JOHN_DOE_ID);

        this.app.runAction(() -> {
            this.app.sessionLost();
            this.app.sessionLost();
        });

        var login = login();
        assertEquals(9, login.scope.error.code());
        this.app.runAction(this.app::sessionLost);
        assertSame("no user, nothing happens", login, login());
    }

    @Test
    public void theUsersSignOut_endsTheSession_andTakesTheSavedCart() {
        signIn();
        this.app.clientSessionStore()
                .set(StorageKeys.CART, DBReset.JOHN_DOE_ID + "|" + DBReset.WILSON_BALL_ID + ":2");

        this.app.runAction(this.app::endSession);

        assertNull(this.app.getSubject());
        assertNull(this.app.clientSessionStore()
                .get(StorageKeys.CART));
        assertNull(this.app.clientPersistentStore()
                .secure()
                .get(StorageKeys.AUTH_TOKEN));
    }

    /**
     * The name comes with the sign-in's event, as {@code p.userName}; a form name without the prefix is no field of the
     * login, and the form is refused.
     */
    @Test
    public void theLoginReadsTheNameFromItsEvent_notFromAFormField() {
        new LoginKeys(this.app).flip();
        var login = login();

        assertThrows(ClientInputException.class, () -> login.scope.sync(Map.of("userName", "someone")));
        assertNull("the form changes nothing", login.scope.userName.get());

        login.scope.onEnter.run("jdoe", "jdoe");
        assertNotNull(this.app.getSubject());
    }
}
