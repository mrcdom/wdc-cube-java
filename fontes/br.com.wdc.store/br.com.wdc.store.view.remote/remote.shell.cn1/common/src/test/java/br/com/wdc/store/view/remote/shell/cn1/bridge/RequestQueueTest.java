package br.com.wdc.store.view.remote.shell.cn1.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The numbering of the page's requests ({@link RequestQueue}), with the steps of the conformance fixtures
 * {@code client/01}, {@code 07}, {@code 08} and {@code 09}: what the handshake says, what goes again after it, and the
 * host's word on what it ran.
 */
class RequestQueueTest {

    private static final String BROWSER = BridgeSession.BROWSER_VSID;
    private static final String VIEW = "c0ffee000001:1";

    private final RequestQueue queue = new RequestQueue();

    private static Map<String, Object> path(String path) {
        Map<String, Object> form = new HashMap<String, Object>();
        form.put("p.path", path);
        return form;
    }

    private static long idOf(Map<String, Object> message) {
        return ((Number) message.get("requestId")).longValue();
    }

    @Test
    void aNewPageSaysSoAndItsStartGoesAfterTheAnswer() {
        long start = queue.add(BROWSER, -1, path("/"));
        Map<String, Object> hello = queue.hello("route.sig", "/", "key", 3);
        assertEquals("route.sig", hello.get("appId"));
        assertEquals(-1L, hello.get("requestId"));
        assertEquals(Boolean.TRUE, hello.get("newPage"));
        assertFalse(hello.containsKey("ping"));
        assertFalse(hello.containsKey("event"));

        queue.handshakeAnswered(-1);
        Map<String, Object> first = queue.next();
        assertEquals(start, idOf(first));
        assertEquals(Arrays.asList(BROWSER + ":-1"), first.get("event"));
        assertEquals("/", ((Map<?, ?>) first.get(BROWSER)).get("p.path"));
        assertNull(queue.next());
    }

    @Test
    void whatWasNotAnsweredGoesAgainAfterTheNextHandshake() {
        long start = queue.add(BROWSER, -1, path("/"));
        queue.handshakeAnswered(-1);
        queue.next();
        queue.answered(start);
        long fire = queue.add(VIEW, 1, null);
        assertEquals(fire, idOf(queue.next()));

        // the socket dropped: the next handshake says the last request answered, and that the page is not new
        Map<String, Object> hello = queue.hello("route.sig", "/", "key", 3);
        assertEquals(start, ((Number) hello.get("requestId")).longValue());
        assertEquals(Boolean.FALSE, hello.get("newPage"));

        queue.handshakeAnswered(start);
        Map<String, Object> again = queue.next();
        assertEquals(fire, idOf(again));
        assertEquals(Arrays.asList(VIEW + ":1"), again.get("event"));
    }

    @Test
    void anAnswerAheadOfThePageNumbersTheNextRequestAfterIt() {
        queue.add(BROWSER, -1, path("/"));
        queue.handshakeAnswered(40);
        assertFalse(queue.hasUnsent(), "the start is done: the host says so");
        assertEquals(41L, queue.add(VIEW, 1, null));
    }

    @Test
    void aDropBeforeAnyAnswerTakesTheHostsWord() {
        long start = queue.add(BROWSER, -1, path("/"));
        // a socket that drops before the handshake's answer: the page is still new
        assertEquals(Boolean.TRUE, queue.hello("route.sig", "/", "key", 3).get("newPage"));
        queue.handshakeAnswered(-1);
        queue.next();
        long fire = queue.add(VIEW, 1, null);
        queue.next();

        // dropped before any answer: -1, though not a new page; the host ran both
        Map<String, Object> hello = queue.hello("route.sig", "/", "key", 3);
        assertEquals(-1L, hello.get("requestId"));
        assertEquals(Boolean.FALSE, hello.get("newPage"));
        queue.handshakeAnswered(fire);
        assertNull(queue.next(), "what the host ran does not go again");
        assertTrue(start < fire);
    }

    @Test
    void theRequestsNotSentGoTogether() {
        queue.handshakeAnswered(-1);
        queue.add(VIEW, 2, path("x"));
        queue.add(BROWSER, 2, null);
        Map<String, Object> message = queue.next();
        assertEquals(1L, idOf(message));
        assertEquals(Arrays.asList(VIEW + ":2", BROWSER + ":2"), message.get("event"));
        assertFalse(message.containsKey(BROWSER), "an event with no form carries none");
    }

    @Test
    void aNewPageCountsFromTheStart() {
        queue.add(BROWSER, -1, path("/"));
        queue.handshakeAnswered(7);
        queue.reset();
        assertEquals(Boolean.TRUE, queue.hello("route.sig", "/", "key", 3).get("newPage"));
        assertEquals(0L, queue.add(BROWSER, -1, path("/")));
    }
}
