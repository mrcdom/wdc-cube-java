package br.com.wdc.store.test.security;

import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.ClassRule;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.ExternalResource;

import br.com.wdc.framework.api.Api;
import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.cube.session.SessionApplication;
import br.com.wdc.store.api.impl.StoreApiImpls;
import br.com.wdc.framework.api.session.SignInChallenge;
import br.com.wdc.framework.api.session.SignInChallenge.UserName;
import br.com.wdc.store.test.mock.StoreApplicationMock;
import br.com.wdc.store.test.util.ResetDatabaseRule;
import br.com.wdc.store.test.util.TestEnvironment;

/**
 * An application whose client is elsewhere (a remote view) runs its sign-in in the server's process, and the sign-in's
 * limit per address counts its client's address, as over REST; an application with no client elsewhere is held by the
 * per-account limit alone.
 */
public class RemoteSignInAddressTest {

    private static final int LIMIT = 2;

    @ClassRule
    public static TestEnvironment env = new TestEnvironment(TestEnvironment.Mode.LOCAL)
            .withAuthRequestsPerMinute(LIMIT);

    @Rule
    public ExternalResource resetDb = new ResetDatabaseRule(env);

    private static StoreApplicationMock applicationAt(String clientAddress) {
        return new StoreApplicationMock((SessionApplication.ActionsOf) StoreApiImpls::actions) {
            @Override
            public String getClientAddress() {
                return clientAddress;
            }
        };
    }

    private static void challenge(StoreApplicationMock app) {
        app.getSession()
                .actions()
                .run(new SignInChallenge()
                        .withUser(new UserName("jdoe")));
    }

    @Test
    public void aRemoteViewsSignIn_countsItsClientsAddress() {
        var app = applicationAt("198.51.100.7");
        try {
            for (int i = 0; i < LIMIT; i++) {
                challenge(app);
            }
            try {
                challenge(app);
                fail("past the limit");
            } catch (ApiException refused) {
                assertTrue(refused.getMessage(), refused.is(Api.Error.TOO_MANY_REQUESTS));
            }
            challenge(applicationAt("203.0.113.9"));
        } finally {
            app.release();
        }
    }

    @Test
    public void anApplicationWithNoClientElsewhere_countsNoAddress() {
        var app = applicationAt(null);
        try {
            for (int i = 0; i < LIMIT + 2; i++) {
                challenge(app);
            }
        } finally {
            app.release();
        }
    }
}
