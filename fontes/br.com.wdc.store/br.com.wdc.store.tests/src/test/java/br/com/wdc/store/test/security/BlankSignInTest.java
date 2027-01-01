package br.com.wdc.store.test.security;

import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.api.ApiSession;
import br.com.wdc.framework.api.session.SessionRenew;
import br.com.wdc.framework.api.session.SessionResume;
import br.com.wdc.framework.api.session.SessionStructs.SessionToken;
import br.com.wdc.framework.api.session.SignIn;
import br.com.wdc.framework.api.session.SignIn.Credentials;
import br.com.wdc.framework.api.session.SignInChallenge;
import br.com.wdc.framework.api.session.SignInChallenge.UserName;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * A blank login, or a blank token to renew or resume a session, is no request in the process either, where no codec
 * reads it: {@code api.INVALID_INPUT}.
 */
public class BlankSignInTest {

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.LOCAL);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    @Test
    public void aBlankUserName_isAnInvalidInput() {
        var actions = TestEnvironment.actions(ApiSession.ANONYMOUS);
        for (var userName : new String[] { "", "   ", "\u00a0", " \u2007\u202f " }) {
            var atTheChallenge = assertThrows(ApiException.class, () -> actions.run(new SignInChallenge()
                    .withUser(new UserName(userName))));
            assertTrue(atTheChallenge.code(), atTheChallenge.is(Api.Error.INVALID_INPUT));

            var atTheLogin = assertThrows(ApiException.class, () -> actions.run(new SignIn()
                    .withCredentials(new Credentials(userName, "AAAA", "AAAA"))));
            assertTrue(atTheLogin.code(), atTheLogin.is(Api.Error.INVALID_INPUT));
        }
    }

    @Test
    public void aBlankToken_isAnInvalidInput() {
        var actions = TestEnvironment.actions(ApiSession.ANONYMOUS);
        var blanks = new SessionToken[] { null, new SessionToken(null), new SessionToken(""), new SessionToken(" "),
                new SessionToken("\u00a0") };
        for (var token : blanks) {
            var atTheRenewal = assertThrows(ApiException.class, () -> actions.run(new SessionRenew()
                    .withRefreshToken(token)));
            assertTrue(atTheRenewal.code(), atTheRenewal.is(Api.Error.INVALID_INPUT));

            var atTheResume = assertThrows(ApiException.class, () -> actions.run(new SessionResume()
                    .withPersistentToken(token)));
            assertTrue(atTheResume.code(), atTheResume.is(Api.Error.INVALID_INPUT));
        }
    }
}
