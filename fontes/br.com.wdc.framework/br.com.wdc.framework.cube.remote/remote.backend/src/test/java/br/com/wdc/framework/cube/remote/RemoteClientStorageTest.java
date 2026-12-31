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
    public void eachValueSetOrRemoved_isTold_afterItIsRecorded() {
        var told = new java.util.ArrayList<Boolean>();
        storage.onChange(() -> told.add(storage.hasChanges()));
        assertFalse(storage.hasChanges());

        storage.session()
                .set("a", "1");
        storage.persistent()
                .secure()
                .set("b", "2");
        storage.persistent()
                .remove("b");

        assertEquals("told each time, with the change already recorded", java.util.List.of(true, true, true), told);
        storage.takeChanges();
        assertFalse(storage.hasChanges());
    }

    @Test
    public void theReconciliation_sendsWhatTheClientLacks_andRemovesWhatItHoldsOver_scopeByScope() {
        storage.persistent()
                .secure()
                .set("token", "t1");
        storage.persistent()
                .set("theme", "dark");
        storage.takeChanges(); // as if sent on a connection that was going away

        var client = scopes(RemoteClientStorage.PERSISTENT, "theme", "dark", "token", "t1", "left", "x");
        storage.reconcile(client);

        var deltas = storage.takeChanges();
        assertEquals("the secure value the client lacks in its secure scope", "t1",
                deltas.get(RemoteClientStorage.PERSISTENT_SECURE)
                        .get("token"));
        var plain = deltas.get(RemoteClientStorage.PERSISTENT);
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
        storage.takeChanges();

        storage.reconcile(null);

        assertEquals("d1", storage.takeChanges()
                .get(RemoteClientStorage.SESSION)
                .get("draft"));
    }

    @Test
    public void aValueThatDoesNotDecipher_isSentAgain() {
        storage.persistent()
                .set("theme", "dark");
        storage.takeChanges();
        var client = new HashMap<String, Object>();
        client.put(RemoteClientStorage.PERSISTENT, Map.of("theme", "not ciphered"));

        storage.reconcile(client);

        assertEquals("dark", storage.takeChanges()
                .get(RemoteClientStorage.PERSISTENT)
                .get("theme"));
    }

    @Test
    public void aDeltaAlreadyPending_staysAsItIs() {
        storage.persistent()
                .remove("theme");
        storage.reconcile(scopes(RemoteClientStorage.PERSISTENT, "theme", "dark"));

        assertNull(storage.wireValue(storage.takeChanges()
                .get(RemoteClientStorage.PERSISTENT)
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
        storage.loadFromBootstrap(scopes(RemoteClientStorage.PERSISTENT, "sec.token", "t", "theme", "dark"));

        assertNull(storage.persistent()
                .get("sec.token"));
        assertEquals("dark", storage.persistent()
                .get("theme"));
        assertTrue(storage.takeChanges() == null);
    }

    @Test
    public void aCopyThatDoesNotKnowWhatTheClientHolds_takesItsValues_andRemovesNothing() {
        storage.markUnknown();
        storage.persistent()
                .set("theme", "light"); // written after the session was made: this one wins
        storage.takeChanges();

        var client = scopes(RemoteClientStorage.PERSISTENT_SECURE, "token", "t1");
        client.putAll(scopes(RemoteClientStorage.PERSISTENT, "theme", "dark", "lang", "pt-BR"));
        storage.reconcile(client);

        assertNull("nothing goes to the client, nothing is removed", storage.takeChanges());
        assertEquals("t1", storage.persistent()
                .secure()
                .get("token"));
        assertEquals("pt-BR", storage.persistent()
                .get("lang"));
        assertEquals("light", storage.persistent()
                .get("theme"));

        // from then on it knows: the next bootstrap is compared
        storage.reconcile(null);
        var deltas = storage.takeChanges();
        assertEquals("t1", deltas.get(RemoteClientStorage.PERSISTENT_SECURE)
                .get("token"));
        assertEquals("light", deltas.get(RemoteClientStorage.PERSISTENT)
                .get("theme"));
    }

    @Test
    public void aValueMovingToTheSecureView_leavesThePlainOne() {
        storage.persistent()
                .set("token", "t1");
        storage.takeChanges();

        storage.persistent()
                .secure()
                .set("token", "t2");

        var deltas = storage.takeChanges();
        assertEquals("t2", deltas.get(RemoteClientStorage.PERSISTENT_SECURE)
                .get("token"));
        var plain = deltas.get(RemoteClientStorage.PERSISTENT);
        assertTrue("the plain scope loses the key", plain.containsKey("token"));
        assertNull(plain.get("token"));
    }

    @Test
    public void aValueMovingToThePlainView_leavesTheSecureOne_andARemovalReachesTheScopeThatHoldsIt() {
        storage.persistent()
                .secure()
                .set("token", "t1");
        storage.takeChanges();

        storage.persistent()
                .set("token", "t2");
        var deltas = storage.takeChanges();
        assertEquals("t2", deltas.get(RemoteClientStorage.PERSISTENT)
                .get("token"));
        assertTrue(deltas.get(RemoteClientStorage.PERSISTENT_SECURE)
                .containsKey("token"));

        storage.persistent()
                .secure()
                .remove("token");
        var removed = storage.takeChanges();
        assertTrue("removed where the client holds it, the plain scope", removed.get(RemoteClientStorage.PERSISTENT)
                .containsKey("token"));
        assertNull(storage.persistent()
                .get("token"));
    }

    @Test
    public void aValueThatLooksLikeAMark_isAValue() {
        storage.session()
                .set("odd", "\0");

        var delta = storage.takeChanges()
                .get(RemoteClientStorage.SESSION)
                .get("odd");
        assertEquals("\0", security.b64Decipher(storage.wireValue(delta)));
    }

    @Test
    public void theDeltasGo_session_persistent_thenPersistentSecure_whateverOrderTheyWereMadeIn() {
        storage.persistentSecure()
                .set("token", "t1");
        storage.persistent()
                .set("theme", "dark");
        storage.session()
                .set("draft", "d1");

        assertEquals(java.util.List.of("session", "persistent", "persistent-secure"),
                new java.util.ArrayList<>(storage.takeChanges()
                        .keySet()));
    }

    /**
     * A message sent while a connection's bootstrap is being compared never takes part of the difference: it takes
     * none or all of it, so the difference goes whole in one message.
     */
    @Test
    public void aMessageTakingTheChangesWhileTheyAreCompared_takesNoneOrAllOfThem() throws Exception {
        int keys = 2_000;
        for (int round = 0; round < 30; round++) {
            var copy = new RemoteClientStorage();
            copy.init(security);
            for (int i = 0; i < keys; i++) {
                copy.session()
                        .set("k" + i, "v" + i);
            }
            copy.takeChanges();

            var done = new java.util.concurrent.atomic.AtomicBoolean();
            var taken = new java.util.concurrent.CopyOnWriteArrayList<Integer>();
            var taker = Thread.ofPlatform()
                    .start(() -> {
                        while (true) {
                            var last = done.get();
                            var changes = copy.takeChanges();
                            if (changes != null) {
                                taken.add(changes.get(RemoteClientStorage.SESSION)
                                        .size());
                            }
                            if (last) {
                                return;
                            }
                        }
                    });
            copy.reconcile(null);
            done.set(true);
            taker.join();

            assertEquals("round " + round, java.util.List.of(keys), taken);
        }
    }
}
