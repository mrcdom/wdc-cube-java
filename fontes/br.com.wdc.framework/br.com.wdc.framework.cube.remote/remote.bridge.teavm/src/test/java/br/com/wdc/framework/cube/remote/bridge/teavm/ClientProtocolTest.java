package br.com.wdc.framework.cube.remote.bridge.teavm;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import org.junit.Test;

/** The client's side of the protocol, a piece at a time: the queue, the keep-alive and the history. */
public class ClientProtocolTest {

    private static final String BROWSER = ScopeCoordinator.BROWSER_VSID;
    private static final String VIEW = "c0ffee000001:1";

    /** A page started, its handshake answered and its start answered: the queue is empty. */
    private static ClientHarness started() {
        var harness = new ClientHarness();
        harness.start("", false, Map.of());
        assertNotNull(harness.nextSent()); // the handshake
        harness.receive(Map.of("requestId", -1, "serverKey", "$serverKey", "protocol", 3));
        var start = harness.nextSent();
        assertEquals(List.of(BROWSER + ":-1"), start.get("event"));
        harness.receive(Map.of("requestId", start.get("requestId")));
        return harness;
    }

    private static long requestIdOf(Map<String, Object> message) {
        return ((Number) message.get("requestId")).longValue();
    }

    @Test
    public void theQueueDropsWhatTheHandshakeAnswerSaysRanAndSendsTheRestAgain() {
        var harness = started();
        harness.client.submit(VIEW, 1);
        long first = requestIdOf(harness.nextSent());
        harness.client.submit(VIEW, 2);
        long second = requestIdOf(harness.nextSent());
        assertEquals(first + 1, second);

        harness.closeSocket(1006);
        harness.awaitReconnect();
        var hello = harness.nextSent();
        assertEquals(first - 1, requestIdOf(hello)); // the last one answered: the start
        harness.receive(Map.of("requestId", first, "serverKey", "$serverKey", "protocol", 3));

        var again = harness.nextSent();
        assertEquals(second, requestIdOf(again));
        assertEquals(List.of(VIEW + ":2"), again.get("event"));
        assertNull(harness.nextSent());
    }

    @Test
    public void aHandshakeAnswerAheadOfThePageNumbersTheNextRequestAfterIt() {
        var harness = started();
        harness.closeSocket(1006);
        harness.awaitReconnect();
        harness.nextSent();
        harness.receive(Map.of("requestId", 1000, "serverKey", "$serverKey", "protocol", 3));

        harness.client.submit(VIEW, 1);
        assertTrue(requestIdOf(harness.nextSent()) > 1000);
    }

    @Test
    public void theFirstMessageAfterTheHandshakeIsAKeepAliveWhenNothingWaits() {
        var harness = started();
        harness.closeSocket(1006);
        harness.awaitReconnect();
        harness.nextSent();
        int before = harness.socket.sent.size();
        harness.receive(Map.of("requestId", 0, "serverKey", "$serverKey", "protocol", 3));
        harness.page.runUntilIdle();

        assertEquals(before + 1, harness.socket.sent.size());
        var keepAlive = JsonParser.parseObject(harness.socket.sent.get(before));
        assertEquals(List.of(ClientHarness.KEEP_ALIVE), keepAlive.get("event"));
        assertEquals(1L, requestIdOf(keepAlive));
        assertFalse(keepAlive.containsKey("ping"));
    }

    @Test
    public void aPageBackOnScreenChecksItsConnectionWithAKeepAlive() {
        var harness = started();
        int before = harness.socket.sent.size();
        harness.page.becomeVisible();
        harness.page.advance(100); // the keep-alive goes a moment later, as any keep-alive asked at once

        assertEquals(before + 1, harness.socket.sent.size());
        var keepAlive = JsonParser.parseObject(harness.socket.sent.get(before));
        assertEquals(List.of(ClientHarness.KEEP_ALIVE), keepAlive.get("event"));
    }

    @Test
    public void aPageBackOnScreenWhileDownSendsNothing() {
        var harness = started();
        var socket = harness.socket;
        harness.closeSocket(1006);
        int before = socket.sent.size();
        harness.page.becomeVisible();
        harness.page.advance(100);

        assertEquals(before, socket.sent.size());
    }

    @Test
    public void theFirstAddressReplacesTheEntryLaterOnesAddOneAndTheSameAddsNone() {
        var harness = started();
        harness.receive(Map.of("requestId", 0, "uri", "a?sign=1"));
        assertEquals("a?sign=1", harness.address());
        assertEquals(0, harness.entriesAdded());

        harness.receive(Map.of("requestId", 0, "uri", "b?sign=2"));
        assertEquals("b?sign=2", harness.address());
        assertEquals(1, harness.entriesAdded());

        harness.receive(Map.of("requestId", 0, "uri", "b?sign=2"));
        assertEquals(1, harness.entriesAdded());
    }

    @Test
    public void whileABackWaitsAnAddressFromAnEarlierRequestChangesNothing() {
        var harness = started();
        harness.receive(Map.of("requestId", 0, "uri", "a?sign=1"));
        harness.receive(Map.of("requestId", 0, "uri", "b?sign=2"));
        harness.back();
        var back = harness.nextSent();
        assertEquals(List.of(BROWSER + ":-2"), back.get("event"));
        assertEquals(Map.of("p.path", "a?sign=1"), back.get(BROWSER));

        harness.receive(Map.of("requestId", requestIdOf(back) - 1, "uri", "b?sign=2"));
        assertEquals("a?sign=1", harness.address());

        // the host does not follow the Back: its answer takes the place of the entry the browser went to
        harness.receive(Map.of("requestId", requestIdOf(back), "uri", "b?sign=2"));
        assertEquals("b?sign=2", harness.address());
        assertEquals(1, harness.entriesAdded());
    }

    @Test
    public void theAddressIsKeptOutsideTheApplicationsStorage() {
        var harness = started();
        harness.receive(Map.of("requestId", 0, "uri", "a?sign=1"));

        assertTrue(harness.tab.persistentStore.all().isEmpty());
        assertEquals("a?sign=1", harness.tab.localItems.get(ClientStorage.BRIDGE_LOCAL_PREFIX + "intent"));
    }

    @Test
    public void aStoppedPageReloadsOnTheAlertsOk() {
        var harness = new ClientHarness();
        harness.start("", false, Map.of());
        harness.nextSent();
        harness.receive(Map.of("requestId", -1, "error", "unsupported-protocol", "protocols", List.of(4)));
        assertTrue(harness.client.isOutdated());

        harness.client.submit(BROWSER, ScopeCoordinator.ON_ALERT_OK);
        assertTrue(harness.tab.reloaded);
    }

    @Test
    public void aPageWithNoCryptographyAtAll_sendsNothing_andSaysItNeedsASecureConnection() {
        // no Web Crypto and no pure JS fallback loaded: the session can't be secured, and a host refuses a handshake
        // without a key
        var harness = new ClientHarness();
        harness.start("", true, Map.of());

        assertTrue("nothing goes out", harness.sentWithin(500).isEmpty());
        assertTrue("the page stops, and does not reconnect", harness.client.isOutdated());
    }
}
