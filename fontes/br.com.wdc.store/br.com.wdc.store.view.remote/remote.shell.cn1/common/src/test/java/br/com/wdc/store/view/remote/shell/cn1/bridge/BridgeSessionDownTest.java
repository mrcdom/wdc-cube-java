package br.com.wdc.store.view.remote.shell.cn1.bridge;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/**
 * What the page takes while it is not connected, as the conformance fixture
 * {@code client/29-no-event-while-the-connection-is-down.json} has it: no event of a view, only its own requests.
 */
class BridgeSessionDownTest {

    private static final String BROWSER = "7b32e816a191:0";
    private static final String VIEW = "c0ffee000001:1";

    @Test
    void whileConnected_everyEventGoes() {
        assertTrue(BridgeSession.takes(false, VIEW, 1));
        assertTrue(BridgeSession.takes(false, BROWSER, -2));
    }

    @Test
    void whileDown_noEventOfAViewNorABackGoes() {
        assertFalse(BridgeSession.takes(true, VIEW, 1));
        assertFalse(BridgeSession.takes(true, BROWSER, -2));
        assertFalse(BridgeSession.takes(true, BROWSER, 1));
    }

    @Test
    void whileDown_thePagesOwnRequestsGo() {
        assertTrue(BridgeSession.takes(true, BROWSER, -1));
        assertTrue(BridgeSession.takes(true, BROWSER, 2));
    }
}
