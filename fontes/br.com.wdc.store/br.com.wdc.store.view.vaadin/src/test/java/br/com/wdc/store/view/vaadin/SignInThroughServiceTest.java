package br.com.wdc.store.view.vaadin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;


import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;

import org.h2.jdbcx.JdbcDataSource;
import org.jooq.SQLDialect;
import org.junit.AfterClass;
import org.junit.BeforeClass;
import org.junit.Test;

import br.com.wdc.framework.api.ApiException;
import br.com.wdc.framework.commons.concurrent.ScheduledExecutor;
import br.com.wdc.framework.commons.util.Defer;
import br.com.wdc.framework.api.security.CryptoProvider;
import br.com.wdc.framework.api.security.JceCryptoProvider;
import br.com.wdc.store.api.impl.StoreApiImpls;
import br.com.wdc.framework.api.session.SessionStructs;
import br.com.wdc.store.domain.StoreConfig;
import br.com.wdc.store.persistence.impl.StoreRepositoryBootstrap;
import br.com.wdc.framework.api.session.UserSession;
import br.com.wdc.store.scripts.sgbd.DBCreate;

/**
 * The sign-in as the Vaadin host wires it ({@link StoreVaadinMain}): through the actions, in the same process, with its
 * remember-me token and its sign-out.
 */
public class SignInThroughServiceTest {

    private static Defer cleanUp;
    private static ScheduledExecutorService executor;

    @BeforeClass
    public static void setUp() throws Exception {
        cleanUp = new Defer();
        CryptoProvider.BEAN.set(new JceCryptoProvider());
        cleanUp.push(() -> CryptoProvider.BEAN.set(null));

        var dataSource = new JdbcDataSource();
        dataSource.setURL("jdbc:h2:mem:vaadin-sign-in;DB_CLOSE_DELAY=-1");
        dataSource.setUser("sa");
        dataSource.setPassword("sa");
        StoreRepositoryBootstrap.initialize(dataSource, false, SQLDialect.H2, cleanUp);
        try (var connection = dataSource.getConnection()) {
            new DBCreate()
                    .withConnection(connection)
                    .run();
        }

        executor = Executors.newSingleThreadScheduledExecutor();
        var scheduler = new ScheduledExecutorVaadinAdapter(executor);
        ScheduledExecutor.BEAN.set(scheduler);
        cleanUp.push(() -> {
            executor.shutdownNow();
            ScheduledExecutor.BEAN.set(null);
        });
        var secret = StoreConfig.requireJwtSecret("vaadin-test-jwt-secret-of-the-sign-in-test");
        StoreRepositoryBootstrap.initializeSecurity(secret, scheduler, cleanUp);
        StoreApiImpls.start(cleanUp);
    }

    @AfterClass
    public static void tearDown() {
        cleanUp.close();
    }

    @Test
    public void signInRememberMeAndSignOut() {
        var session = new UserSession(StoreApiImpls::actions);
        var signedIn = session.signIn("admin", "admin");
        assertTrue(session.isOpen());
        assertNotNull(signedIn.persistentToken());

        var again = new UserSession(StoreApiImpls::actions);
        var user = again.resume(signedIn.persistentToken());
        assertNotNull(user);
        assertEquals(signedIn.user().id(), user.id());

        again.signOut();
        assertFalse(again.isOpen());
        session.signOut();
    }

    @Test
    public void aWrongPasswordIsRefused() {
        var session = new UserSession(StoreApiImpls::actions);
        var failure = assertThrows(ApiException.class, () -> session.signIn("admin", "wrong"));
        assertTrue(failure.is(SessionStructs.Error.INVALID_CREDENTIALS));
        assertFalse(session.isOpen());
    }
}
