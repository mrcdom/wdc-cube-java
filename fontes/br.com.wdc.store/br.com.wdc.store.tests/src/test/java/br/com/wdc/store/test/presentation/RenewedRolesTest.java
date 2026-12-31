package br.com.wdc.store.test.presentation;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import br.com.wdc.framework.api.session.SessionRenew;
import br.com.wdc.framework.api.session.SessionStructs.SessionUser;
import br.com.wdc.framework.api.session.SessionStructs.SignedIn;
import br.com.wdc.store.presentation.presenter.open.login.LoginKeys;
import br.com.wdc.store.test.mock.viewimpl.LoginViewMock;
import br.com.wdc.store.test.util.BasePresentationTest;

/**
 * A renewal of the session answers the roles the user holds now, and the application takes them: the screens offer
 * what the user may do from then on.
 */
public class RenewedRolesTest extends BasePresentationTest {

    private void signIn(String userName) {
        new LoginKeys(this.app).flip();
        var rootView = this.app.getRootView();
        var loginView = LoginViewMock.cast(this.app.viewOf(rootView.scope.content.get()));
        loginView.scope.userName.set(userName);
        loginView.scope.onEnter.run(userName, userName);
    }

    /** The renewals answer the user with {@code roles}, whatever the server said. */
    private void renewalsAnswer(List<String> roles) {
        this.intercepts.around(SessionRenew.class, (action, next) -> {
            var outcome = next.run(action);
            var signedIn = outcome.signedIn();
            var user = signedIn.user();
            return new SessionRenew.Outcome(new SignedIn(new SessionUser(user.id(), user.name(), roles),
                    signedIn.accessToken(), signedIn.refreshToken(), signedIn.expiresAt(), signedIn.serverSignature(),
                    signedIn.persistentToken()), outcome.timing());
        });
    }

    @Test
    public void theRolesARenewalAnswers_areTheSubjects() {
        signIn("jdoe");
        assertEquals(List.of("CUSTOMER"), this.app.getSubject()
                .getRoles());
        renewalsAnswer(List.of("CUSTOMER", "MANAGER"));

        var session = this.app.getSession();
        assertTrue("renewed", session.renew(session.accessToken()));

        assertEquals(List.of("CUSTOMER", "MANAGER"), this.app.getSubject()
                .getRoles());
    }

    @Test
    public void aRenewalWithTheSameRoles_keepsThem() {
        signIn("admin");
        var session = this.app.getSession();
        assertTrue("renewed", session.renew(session.accessToken()));

        assertEquals(List.of("ADMIN"), this.app.getSubject()
                .getRoles());
    }
}
