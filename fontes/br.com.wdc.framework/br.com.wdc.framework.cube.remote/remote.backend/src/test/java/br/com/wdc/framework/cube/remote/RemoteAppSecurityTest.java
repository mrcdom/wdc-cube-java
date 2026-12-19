package br.com.wdc.framework.cube.remote;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;

import org.junit.Test;

/** The host's signatures: of a session id, and of an address — what tells the host's own from a forged one. */
public class RemoteAppSecurityTest {

    private static byte[] key(int seed) {
        var key = new byte[32];
        key[0] = (byte) seed;
        return key;
    }

    private final RemoteAppSecurity security = RemoteAppSecurity.withKey(key(1));

    @Test
    public void sessionIds_areNewEachTime_andTheHostKnowsItsOwn() {
        var ids = new HashSet<String>();
        for (int i = 0; i < 100; i++) {
            var id = security.newSessionId();
            assertTrue(id, security.isSessionId(id));
            assertTrue("never the same id twice", ids.add(id));
        }
    }

    @Test
    public void aForgedOrMangledSessionId_isNotOne() {
        var id = security.newSessionId();
        var dot = id.indexOf('.');
        assertFalse(security.isSessionId(id.substring(0, dot) + ".wrong"));
        assertFalse(security.isSessionId("x" + id));
        assertFalse(security.isSessionId(id + ".x"));
        assertFalse(security.isSessionId(id.substring(0, dot)));
        assertFalse(security.isSessionId("." + id.substring(dot + 1)));
        assertFalse(security.isSessionId(""));
        assertFalse(security.isSessionId(null));
        assertFalse("another key's id", RemoteAppSecurity.withKey(key(2))
                .isSessionId(id));
    }

    @Test
    public void aSignature_isTheContentsAndTheKeys() {
        var signature = security.signAddress("receipt?purchaseId=5&made=true");
        assertFalse(signature.isEmpty());
        assertEquals(signature, security.signAddress("receipt?purchaseId=5&made=true"));
        assertNotEquals(signature, security.signAddress("receipt?purchaseId=6&made=true"));
        assertNotEquals(signature, RemoteAppSecurity.withKey(key(2))
                .signAddress("receipt?purchaseId=5&made=true"));

        assertTrue(security.verifyAddress("receipt?purchaseId=5&made=true", signature));
        assertFalse(security.verifyAddress("receipt?purchaseId=6&made=true", signature));
        assertFalse(security.verifyAddress("receipt?purchaseId=5&made=true", signature + "x"));
        assertFalse(security.verifyAddress("receipt?purchaseId=5&made=true", ""));
        assertFalse(security.verifyAddress("receipt?purchaseId=5&made=true", null));
        assertFalse(security.verifyAddress(null, signature));
    }

    /** A key written with the other Base64 alphabet, or too short, stops the start saying which setting is wrong. */
    @Test
    public void aConfiguredKeyThatIsNoKey_isRefusedByName_withoutShowingIt() {
        for (var invalid : new String[] { "+/+/+/+/+/+/+/+/+/+/+/+/+/+/+/+/+/+/+/+/+/8=", "dG9vLXNob3J0" }) {
            var refused = assertThrows(IllegalStateException.class, () -> fromConfigured(invalid));
            assertTrue(refused.getMessage(), refused.getMessage()
                    .contains(RemoteAppSecurity.SIGNING_KEY_PROPERTY));
            assertFalse(refused.getMessage(), refused.getMessage()
                    .contains(invalid));
        }
        assertNotNull(fromConfigured(RemoteAppSecurity.newEncodedKey()));
    }

    private static RemoteAppSecurity fromConfigured(String encoded) {
        System.setProperty(RemoteAppSecurity.SIGNING_KEY_PROPERTY, encoded);
        try {
            return RemoteAppSecurity.fromSystemProperty();
        } finally {
            System.clearProperty(RemoteAppSecurity.SIGNING_KEY_PROPERTY);
        }
    }

    /** What the host signed as an address never passes for a session id: one valid id, the same for everyone. */
    @Test
    public void anAddressTheHostSigned_isNoSessionId() {
        var address = "login";
        assertFalse(security.isSessionId(address + "." + security.signAddress(address)));
        assertFalse(security.verifyAddress(address, security.newSessionId()
                .substring(security.newSessionId()
                        .indexOf('.') + 1)));
    }
}
