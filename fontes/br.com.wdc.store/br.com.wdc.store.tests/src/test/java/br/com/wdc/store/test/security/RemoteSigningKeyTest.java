package br.com.wdc.store.test.security;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;

import org.junit.Test;

import br.com.wdc.framework.commons.net.TrustedProxies;
import br.com.wdc.framework.cube.remote.RemoteAppSecurity;
import br.com.wdc.store.domain.StoreConfig;
import br.com.wdc.store.view.remote.host.RemoteHostBootstrap;
import br.com.wdc.store.view.remote.host.RemoteSigningKey;

import io.javalin.Javalin;

/** Instances with the same JWT secret sign remote session ids with the same key; another secret, another key. */
public class RemoteSigningKeyTest {

    @Test
    public void theSameSecret_givesTheSameKey_andAnotherSecretAnother() {
        var key = RemoteSigningKey.from("a-long-random-secret");
        assertEquals(32, key.length);
        assertArrayEquals(key, RemoteSigningKey.from("a-long-random-secret"));
        assertFalse(Arrays.equals(key, RemoteSigningKey.from("another-long-random-secret")));
    }

    @Test
    public void aSessionIdMadeByOneInstance_isAcceptedByAnotherOfTheSameConfiguration_only() {
        // instance A makes the id the page carries
        var id = RemoteAppSecurity.withKey(RemoteSigningKey.from("the-deployment-secret"))
                .newSessionId();

        // instance B, configured with another secret, refuses it
        assertFalse(RemoteAppSecurity.withKey(RemoteSigningKey.from("another-deployment-secret"))
                .isSessionId(id));

        // instance B, with the same configuration as A, accepts it
        assertTrue(RemoteAppSecurity.withKey(RemoteSigningKey.from("the-deployment-secret"))
                .isSessionId(id));
    }

    @Test
    public void withoutAJwtSecret_theRemoteHostDoesNotStart() {
        var before = StoreConfig.getJwtSecret();
        try {
            StoreConfig.Internals.setJwtSecret(null);
            Throwable refused = assertThrows(RuntimeException.class,
                    () -> Javalin.create(config -> new RemoteHostBootstrap().configure(config, TrustedProxies.NONE, origin -> false)));
            while (!(refused instanceof IllegalStateException) && refused.getCause() != null) {
                refused = refused.getCause();
            }
            assertTrue(String.valueOf(refused.getMessage()), String.valueOf(refused.getMessage())
                    .contains("security.jwt.secret"));
        } finally {
            StoreConfig.Internals.setJwtSecret(before);
        }
    }
}
