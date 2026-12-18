package br.com.wdc.store.view.remote.shell.cn1.bridge;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.jupiter.api.Test;

/**
 * The hold of a navigation whose loads are pending ({@link NavigationHold}, protocol §9.3), with the messages of the
 * conformance fixture {@code client/05-pending-navigation.json}: a navigation's message that says more is coming is
 * held, with those after it, until one says nothing more is, or the hold's time is over; a pending message with no
 * address is applied at once.
 */
class BridgeSessionHoldTest {

    private static final String VSID = "c8a1f0e2b7d4:5";

    private final Map<String, Map<String, Object>> scopes = new HashMap<>();
    /** How many times the messages were applied: each release is one EDT task, so one drawing. */
    private final List<Integer> applied = new ArrayList<>();
    private final List<Runnable> timers = new ArrayList<>();
    private final List<Long> delays = new ArrayList<>();

    private final NavigationHold<Map<String, Object>> hold = new NavigationHold<>((task, delayMs) -> {
        timers.add(task);
        delays.add(delayMs);
        return () -> timers.remove(task);
    }, this::apply);

    private void apply(Map<String, Object> message) {
        for (Object scope : (List<?>) message.get("scopes")) {
            @SuppressWarnings("unchecked")
            Map<String, Object> map = (Map<String, Object>) scope;
            BridgeSession.applyScope(scopes, map);
        }
        applied.add(1);
    }

    private void receive(String json) {
        Map<String, Object> message = BridgeSession.parse(json);
        hold.offer(message, NavigationHold.isPending(message), NavigationHold.isNavigation(message));
    }

    private Object field(String name) {
        Object value = scopes.get(VSID).get(name);
        return value instanceof Number ? (Object) ((Number) value).intValue() : value;
    }

    @Test
    void aPendingNavigationIsHeldUntilTheLoadsAreAnswered() {
        receive("{\"scopes\":[{\"#\":\"" + VSID + "\",\"name\":\"Product A\",\"quantity\":1}]}");
        assertEquals(1, field("quantity"));

        receive("{\"uri\":\"home\",\"pending\":true,\"scopes\":[{\"#\":\"" + VSID + "\",\"~\":true,\"quantity\":2}]}");
        assertEquals(1, field("quantity"));
        assertEquals(1000L, delays.get(0).longValue());

        receive("{\"pending\":true,\"scopes\":[{\"#\":\"" + VSID + "\",\"~\":true,\"name\":\"Product B\"}]}");
        assertEquals("Product A", field("name"));
        assertEquals(1, field("quantity"));

        receive("{\"pending\":false,\"scopes\":[{\"#\":\"" + VSID + "\",\"~\":true,\"quantity\":3}]}");
        assertEquals("Product B", field("name"));
        assertEquals(3, field("quantity"));
        assertFalse(hold.isHolding());
        assertTrue(timers.isEmpty(), "the hold's timer is cancelled");

        receive("{\"pending\":true,\"scopes\":[{\"#\":\"" + VSID + "\",\"~\":true,\"quantity\":4}]}");
        assertEquals(4, field("quantity"));
        assertEquals(5, applied.size());
    }

    @Test
    void aPendingMessageWithNoAddressIsAppliedAtOnce() {
        receive("{\"pending\":true,\"scopes\":[{\"#\":\"" + VSID + "\",\"name\":\"Product A\"}]}");

        assertEquals("Product A", field("name"));
        assertFalse(hold.isHolding());
        assertTrue(timers.isEmpty());
    }

    @Test
    void theHoldEndsWhenItsTimeIsOver() {
        receive("{\"uri\":\"home\",\"pending\":true,\"scopes\":[{\"#\":\"" + VSID + "\",\"name\":\"Product A\"}]}");
        receive("{\"pending\":true,\"scopes\":[{\"#\":\"" + VSID + "\",\"~\":true,\"quantity\":2}]}");
        assertTrue(scopes.isEmpty());

        timers.get(0).run();

        assertEquals("Product A", field("name"));
        assertEquals(2, field("quantity"));
        assertFalse(hold.isHolding());
    }

    @Test
    void anEarlierHoldsTimeDoesNotEndTheNextHold() {
        receive("{\"uri\":\"home\",\"pending\":true,\"scopes\":[{\"#\":\"" + VSID + "\",\"name\":\"Product A\"}]}");
        Runnable first = timers.get(0);
        receive("{\"scopes\":[{\"#\":\"" + VSID + "\",\"~\":true,\"quantity\":1}]}");
        receive("{\"uri\":\"cart\",\"pending\":true,\"scopes\":[{\"#\":\"" + VSID + "\",\"~\":true,\"quantity\":2}]}");

        first.run(); // already on its way to the EDT when the first hold ended

        assertTrue(hold.isHolding());
        assertEquals(1, field("quantity"));
    }

    @Test
    void aDroppedHoldAppliesNothing() {
        receive("{\"uri\":\"home\",\"pending\":true,\"scopes\":[{\"#\":\"" + VSID + "\",\"name\":\"Product A\"}]}");

        hold.drop();

        assertFalse(hold.isHolding());
        assertTrue(timers.isEmpty());
        assertTrue(scopes.isEmpty());
    }
}
