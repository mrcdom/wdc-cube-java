package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.HashMap;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;

/**
 * The host's copy of what the client stores: the bootstrap of a connection to a session that already exists is
 * compared with it, scope by scope, and the keys the browser clients keep their secure values under are refused in the
 * plain scopes.
 */
public class RemoteClientStorageTest {

    private RemoteDataSecurity security;
    private RemoteClientStorage storage;

    @Before
    public void setUp() {
        security = new RemoteDataSecurity();
        security.useKey(new byte[32]);
        storage = new RemoteClientStorage();
        storage.init(security);
    }

    private Map<String, Object> scopes(String scope, String... pairs) {
        var values = new HashMap<String, Object>();
        for (int i = 0; i < pairs.length; i += 2) {
            values.put(pairs[i], security.b64Cipher(pairs[i + 1]));
        }
        var result = new HashMap<String, Object>();
        result.put(scope, values);
        return result;
    }

    @Test
    public void theReconciliation_sendsWhatTheClientLacks_andRemovesWhatItHoldsOver_scopeByScope() {
        storage.persistent()
                .secure()
                .set("token", "t1");
        storage.persistent()
                .set("theme", "dark");
        storage.drainDeltas(); // as if sent on a connection that was going away

        var client = scopes(RemoteClientStorage.SCOPE_PERSISTENT, "theme", "dark", "token", "t1", "left", "x");
        storage.reconcile(client);

        var deltas = storage.drainDeltas();
        assertEquals("the secure value the client lacks in its secure scope", "t1",
                deltas.get(RemoteClientStorage.SCOPE_PERSISTENT_SECURE)
                        .get("token"));
        var plain = deltas.get(RemoteClientStorage.SCOPE_PERSISTENT);
        assertFalse("a value the client holds does not go again", plain.containsKey("theme"));
        assertNull("the secure value held as a plain one is removed there", storage.wireValue(plain.get("token")));
        assertNull("a key the session does not have is removed", storage.wireValue(plain.get("left")));
        assertEquals("the session's copy does not change", "dark", storage.persistent()
                .get("theme"));
    }

    @Test
    public void theReconciliation_ofAClientThatHoldsNothing_sendsEverything() {
        storage.session()
                .set("draft", "d1");
        storage.drainDeltas();

        storage.reconcile(null);

        assertEquals("d1", storage.drainDeltas()
                .get(RemoteClientStorage.SCOPE_SESSION)
                .get("draft"));
    }

    @Test
    public void aValueThatDoesNotDecipher_isSentAgain() {
        storage.persistent()
                .set("theme", "dark");
        storage.drainDeltas();
        var client = new HashMap<String, Object>();
        client.put(RemoteClientStorage.SCOPE_PERSISTENT, Map.of("theme", "not ciphered"));

        storage.reconcile(client);

        assertEquals("dark", storage.drainDeltas()
                .get(RemoteClientStorage.SCOPE_PERSISTENT)
                .get("theme"));
    }

    @Test
    public void aDeltaAlreadyPending_staysAsItIs() {
        storage.persistent()
                .remove("theme");
        storage.reconcile(scopes(RemoteClientStorage.SCOPE_PERSISTENT, "theme", "dark"));

        assertNull(storage.wireValue(storage.drainDeltas()
                .get(RemoteClientStorage.SCOPE_PERSISTENT)
                .get("theme")));
    }

    @Test
    public void aPlainScope_refusesAReservedKey_andTheSecureScopeTakesIt() {
        assertThrows(IllegalArgumentException.class, () -> storage.persistent()
                .set("sec.token", "t"));
        assertThrows(IllegalArgumentException.class, () -> storage.session()
                .set("sec.token", "t"));
        storage.persistent()
                .secure()
                .set("sec.token", "t");
        assertEquals("t", storage.persistent()
                .secure()
                .get("sec.token"));
    }

    @Test
    public void aReservedKeyInAPlainScopeOfTheBootstrap_isLeftOut() {
        storage.loadFromBootstrap(scopes(RemoteClientStorage.SCOPE_PERSISTENT, "sec.token", "t", "theme", "dark"));

        assertNull(storage.persistent()
                .get("sec.token"));
        assertEquals("dark", storage.persistent()
                .get("theme"));
        assertTrue(storage.drainDeltas() == null);
    }

    @Test
    public void aCopyThatDoesNotKnowWhatTheClientHolds_takesItsValues_andRemovesNothing() {
        storage.markUnknown();
        storage.persistent()
                .set("theme", "light"); // written after the session was made: this one wins
        storage.drainDeltas();

        var client = scopes(RemoteClientStorage.SCOPE_PERSISTENT_SECURE, "token", "t1");
        client.putAll(scopes(RemoteClientStorage.SCOPE_PERSISTENT, "theme", "dark", "lang", "pt-BR"));
        storage.reconcile(client);

        assertNull("nothing goes to the client, nothing is removed", storage.drainDeltas());
        assertEquals("t1", storage.persistent()
                .secure()
                .get("token"));
        assertEquals("pt-BR", storage.persistent()
                .get("lang"));
        assertEquals("light", storage.persistent()
                .get("theme"));

        // from then on it knows: the next bootstrap is compared
        storage.reconcile(null);
        var deltas = storage.drainDeltas();
        assertEquals("t1", deltas.get(RemoteClientStorage.SCOPE_PERSISTENT_SECURE)
                .get("token"));
        assertEquals("light", deltas.get(RemoteClientStorage.SCOPE_PERSISTENT)
                .get("theme"));
    }
}

