package br.com.wdc.store.test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.After;
import org.junit.Before;
import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.domain.security.AuthenticationService;
import br.com.wdc.framework.api.security.JceCryptoProvider;
import br.com.wdc.framework.domain.security.PasswordVerifiers;
import br.com.wdc.framework.api.security.Scram;
import br.com.wdc.store.domain.StoreTransactions;
import br.com.wdc.store.domain.user.User;
import br.com.wdc.store.domain.user.UserRepository;
import br.com.wdc.store.i18n.Messages;
import br.com.wdc.store.persistence.impl.StoreDSLContext;
import br.com.wdc.store.persistence.impl.scheme.Tables;
import br.com.wdc.store.persistence.impl.security.AuthenticationServiceImpl;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.scripts.sgbd.DBReset;
import br.com.wdc.store.test.mock.StoreApplicationMock;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.presentation.StorageKeys;
import br.com.wdc.store.presentation.presenter.RootPresenter;
import br.com.wdc.store.presentation.StoreSession;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * A view whose presenters run in the server follows its user: its sign-in holds a session of the API, as any client's
 * does; a change to the user (the login, the password, the roles) ends that session — told after the change commits —,
 * and the view is signed out; a view whose session stands stays signed in. A persistent token made before the change
 * no longer signs in.
 */
public class RemoteViewFollowsTheUserTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.LOCAL);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    private StoreApplicationMock app;

    @Before
    public void newApplication() {
        app = new StoreApplicationMock();
    }

    @After
    public void releaseIt() {
        app.release();
    }

    private void signIn(String user) {
        new LoginKeys(app).flip();
        var loginView = LoginViewMock.cast(app.viewOf(app.getRootView().scope.content.get()));
        loginView.scope.userName.set(user);
        loginView.scope.onEnter.run(user, user);
        assertNotNull("signed in", app.getSubject());
    }

    private static AuthenticationServiceImpl auth() {
        return (AuthenticationServiceImpl) AuthenticationService.BEAN.get();
    }

    private static void changePassword(long userId, String password) {
        UserRepository.BEAN.get()
                .update(new User()
                        .withId(userId)
                        .withPassword(PasswordVerifiers.fromPassword(password)), null, new User()
                                .withPassword("p"));
    }

    private static int persistentSignInsOf(long userId) {
        return StoreDSLContext.BEAN.get()
                .fetchCount(Tables.EN_PERSISTENT_LOGIN, Tables.EN_PERSISTENT_LOGIN.USERID.eq(userId));
    }

    private static int apiSessionsOf(long userId) {
        return StoreDSLContext.BEAN.get()
                .fetchCount(Tables.EN_USER_SESSION, Tables.EN_USER_SESSION.USERID.eq(userId));
    }

    @Test
    public void aSignInInTheServer_holdsASessionOfTheApi() {
        signIn("jdoe");

        assertEquals(1, apiSessionsOf(DBReset.JOHN_DOE_ID));
    }

    /**
     * A view's application ends (its page closed, or its remote session let go of): the session of the API it held
     * ends with it, and the persistent sign-in stays, for the page that comes back to sign in with.
     */
    @Test
    public void aReleasedView_endsItsSessionOfTheApi_andKeepsThePersistentSignIn() {
        signIn("jdoe");
        var token = app.clientPersistentStore()
                .secure()
                .get(StorageKeys.AUTH_TOKEN);
        assertNotNull("the sign-in is remembered", token);

        app.release();

        assertEquals("its session ended", 0, apiSessionsOf(DBReset.JOHN_DOE_ID));
        var comeBack = new StoreSession(TestEnvironment::actions);
        assertNotNull("the persistent sign-in signs in again", comeBack.resume(token));
        comeBack.close();
        assertEquals(0, apiSessionsOf(DBReset.JOHN_DOE_ID));
    }

    /**
     * A sign-in still on its way when the application ends: the session it opens is ended when it comes, with the
     * persistent sign-in it made, which no client is left to keep.
     */
    @Test
    public void aSignInThatComesAfterTheRelease_isEnded_withThePersistentSignInItMade() {
        var before = persistentSignInsOf(DBReset.JOHN_DOE_ID);
        var session = new StoreSession(TestEnvironment::actions);
        session.close();

        assertThrows(IllegalStateException.class, () -> session.signIn("jdoe", "jdoe"));

        assertEquals("no session is left open", 0, apiSessionsOf(DBReset.JOHN_DOE_ID));
        assertEquals("no persistent sign-in is left", before, persistentSignInsOf(DBReset.JOHN_DOE_ID));
    }

    /**
     * An action still running when the application ends finds the session ended: the user is not signed out, so the
     * persistent sign-in stays, on the server and in what the client keeps.
     */
    @Test
    public void anActionThatFindsTheSessionClosedByTheRelease_keepsThePersistentSignIn() {
        signIn("jdoe");
        var token = app.clientPersistentStore()
                .secure()
                .get(StorageKeys.AUTH_TOKEN);
        assertNotNull("the sign-in is remembered", token);

        app.getSession().close();
        ((RootPresenter) app.getRootPresenter()).expireSession();

        assertEquals("the client still keeps it", token, app.clientPersistentStore()
                .secure()
                .get(StorageKeys.AUTH_TOKEN));
        var comeBack = new StoreSession(TestEnvironment::actions);
        assertNotNull("the persistent sign-in signs in again", comeBack.resume(token));
        comeBack.close();
    }

    @Test
    public void aViewWhoseUserChanged_isSignedOut_andTold() {
        signIn("jdoe");
        changePassword(DBReset.JOHN_DOE_ID, "a-new-one");

        app.getRootPresenter()
                .signOutIfChanged();

        assertNull(app.getSubject());
        var login = LoginViewMock.cast(app.viewOf(app.getRootView().scope.content.get()));
        assertEquals("the login says why the user is back", Messages.errorSigninSessionEnded(),
                login.scope.error.message());
        assertEquals(9, login.scope.error.code());
        assertEquals("not a toast", Integer.valueOf(0), app.getRootView().scope.errorSeq.get());
    }

    @Test
    public void theSavedCart_staysWhenTheSessionEnds_forTheSameUser() {
        signIn("jdoe");
        app.clientSessionStore().set(StorageKeys.CART, DBReset.JOHN_DOE_ID + "|" + DBReset.WILSON_BALL_ID + ":2");
        auth().endSessionsOf(DBReset.JOHN_DOE_ID);

        app.getRootPresenter()
                .signOutIfChanged();

        assertNull(app.getSubject());
        assertEquals("kept, under its user's id", DBReset.JOHN_DOE_ID + "|" + DBReset.WILSON_BALL_ID + ":2",
                app.clientSessionStore().get(StorageKeys.CART));

        signIn("jdoe");
        assertEquals("the same user finds it", 2, app.getCart().getItemCount());
    }

    @Test
    public void theSavedCart_isNotAnotherUsers() {
        signIn("jdoe");
        app.clientSessionStore().set(StorageKeys.CART, DBReset.JOHN_DOE_ID + "|" + DBReset.WILSON_BALL_ID + ":2");
        auth().endSessionsOf(DBReset.JOHN_DOE_ID);
        app.getRootPresenter()
                .signOutIfChanged();

        signIn("jroe");

        assertEquals("another user's Home leaves it out", 0, app.getCart().getItemCount());
    }

    @Test
    public void aViewWhoseSessionStands_staysSignedIn() {
        signIn("jdoe");
        auth().endSessionsOf(DBReset.JANE_ROE_ID); // another user's

        app.getRootPresenter()
                .signOutIfChanged();

        assertNotNull(app.getSubject());
    }

    @Test
    public void aViewWhoseSessionEnded_isSignedOut() {
        signIn("jdoe");
        auth().endSessionsOf(DBReset.JOHN_DOE_ID);

        app.getRootPresenter()
                .signOutIfChanged();

        assertNull(app.getSubject());
    }

    @Test
    public void theNotice_comesAfterTheCommit_andNotForAChangeRolledBack() throws Exception {
        var told = new CopyOnWriteArrayList<Long>();
        try (var _ = auth().onUserSessionsEnded(told::add)) {
            StoreTransactions.BEAN.get()
                    .required(tx -> {
                        auth().endSessionsOf(DBReset.JOHN_DOE_ID);
                        assertEquals("not before the commit", List.of(), told);
                    });
            assertEquals(List.of(DBReset.JOHN_DOE_ID), told);

            told.clear();
            StoreTransactions.BEAN.get()
                    .required(tx -> {
                        auth().endSessionsOf(DBReset.JANE_ROE_ID);
                        tx.setRollbackOnly();
                    });
            assertEquals("a change rolled back signs no one out", List.of(), told);
        }
    }

    @Test
    public void aPersistentTokenMadeBeforeTheUserChanged_noLongerSignsIn() {
        var scram = new Scram(new JceCryptoProvider());
        var challenge = auth().challenge("jdoe");
        var result = auth().login("jdoe", scram.respond("jdoe", "jdoe", challenge.nonce(), challenge.salt(), challenge.iterations())
                .proof(), challenge.nonce(), true);
        var token = result.persistentToken();
        assertNotNull("valid while the user is the same", auth().loginWithPersistentToken(token));

        changePassword(DBReset.JOHN_DOE_ID, "a-new-one");

        assertNull(auth().loginWithPersistentToken(token));
    }
}
